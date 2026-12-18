package com.villaai.wallet;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.villaai.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WalletService {
    private final UserWalletMapper walletMapper;
    private final WalletTxMapper txMapper;

    public UserWallet getOrCreateWallet(Long userId) {
        UserWallet wallet = walletMapper.selectOne(new LambdaQueryWrapper<UserWallet>()
                .eq(UserWallet::getUserId, userId));
        if (wallet != null) {
            return wallet;
        }
        UserWallet created = new UserWallet();
        created.setUserId(userId);
        created.setBalanceCny(BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP));
        created.setFrozenCny(BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP));
        created.setTotalRechargedCny(BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP));
        created.setTotalConsumedCny(BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP));
        created.setAllowOverdraft(0);
        created.setVersion(0);
        walletMapper.insert(created);
        return created;
    }

    /**
     * 在事务内使用 InnoDB 唯一索引行锁（SELECT ... FOR UPDATE）读取最新已提交余额，
     * 彻底避免高并发虚拟线程在 REPEATABLE READ 快照下发生漏退或超扣。
     */
    private UserWallet lockWalletForUpdate(Long userId) {
        UserWallet w = walletMapper.selectByUserIdForUpdate(userId);
        if (w != null) {
            return w;
        }
        getOrCreateWallet(userId);
        UserWallet locked = walletMapper.selectByUserIdForUpdate(userId);
        return locked != null ? locked : getOrCreateWallet(userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public WalletTx recharge(Long userId, String txType, BigDecimal amountCny, Long operatorId, String remark) {
        if (amountCny == null || amountCny.compareTo(BigDecimal.ZERO) == 0) {
            throw new BusinessException("变动金额不能为 0");
        }
        BigDecimal delta = amountCny.setScale(6, RoundingMode.HALF_UP);
        UserWallet w = lockWalletForUpdate(userId);
        BigDecimal before = w.getBalanceCny();
        BigDecimal after = before.add(delta).setScale(6, RoundingMode.HALF_UP);
        if (after.compareTo(BigDecimal.ZERO) < 0 && w.getAllowOverdraft() == 0) {
            throw new BusinessException("调账后余额不能为负数");
        }
        w.setBalanceCny(after);
        if (("RECHARGE".equals(txType) || "GIFT".equals(txType)) && delta.compareTo(BigDecimal.ZERO) > 0) {
            w.setTotalRechargedCny(w.getTotalRechargedCny().add(delta).setScale(6, RoundingMode.HALF_UP));
        }
        walletMapper.updateById(w);
        return recordTx(w.getId(), userId, txType, delta, before, after, null, operatorId, remark);
    }

    /**
     * 提交任务前预冻结估算费用，余额不足且不允许透支时拒绝提交。
     */
    @Transactional(rollbackFor = Exception.class)
    public void freezeForTask(Long userId, Long taskId, BigDecimal estimatedCny) {
        BigDecimal amount = estimatedCny.max(BigDecimal.ZERO).setScale(6, RoundingMode.HALF_UP);
        if (amount.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        UserWallet w = lockWalletForUpdate(userId);
        BigDecimal before = w.getBalanceCny();
        if (w.getAllowOverdraft() == 0 && before.compareTo(amount) < 0) {
            throw new BusinessException("余额不足（当前可用 ¥" + before.setScale(2, RoundingMode.HALF_UP)
                    + "，本次预计需要 ¥" + amount.setScale(2, RoundingMode.HALF_UP) + "），请联系管理员充值");
        }
        BigDecimal after = before.subtract(amount).setScale(6, RoundingMode.HALF_UP);
        w.setBalanceCny(after);
        w.setFrozenCny(w.getFrozenCny().add(amount).setScale(6, RoundingMode.HALF_UP));
        walletMapper.updateById(w);
        recordTx(w.getId(), userId, "FREEZE", amount.negate(), before, after, taskId, null, "生成任务预冻结算力额度");
    }

    /**
     * 任务完成后按实际费用结算（多退少补）：
     * 从冻结额中核销，实际小于冻结则自动退回可用余额，实际大于冻结则补扣差额。
     */
    @Transactional(rollbackFor = Exception.class)
    public UserWallet settleTask(Long userId, Long taskId, BigDecimal frozenCny, BigDecimal actualBilledCny) {
        BigDecimal frozen = frozenCny == null ? BigDecimal.ZERO : frozenCny.setScale(6, RoundingMode.HALF_UP);
        BigDecimal actual = actualBilledCny == null ? BigDecimal.ZERO : actualBilledCny.setScale(6, RoundingMode.HALF_UP);
        BigDecimal diff = frozen.subtract(actual).setScale(6, RoundingMode.HALF_UP);

        UserWallet w = lockWalletForUpdate(userId);
        BigDecimal before = w.getBalanceCny();
        BigDecimal newFrozen = w.getFrozenCny().subtract(frozen).max(BigDecimal.ZERO).setScale(6, RoundingMode.HALF_UP);
        BigDecimal after = before.add(diff).setScale(6, RoundingMode.HALF_UP);

        w.setFrozenCny(newFrozen);
        w.setBalanceCny(after);
        w.setTotalConsumedCny(w.getTotalConsumedCny().add(actual).setScale(6, RoundingMode.HALF_UP));
        walletMapper.updateById(w);

        recordTx(w.getId(), userId, "CONSUME", actual.negate(), before, before, taskId, null,
                "任务完成按实消耗结算 ¥" + actual.setScale(4, RoundingMode.HALF_UP));
        if (diff.compareTo(BigDecimal.ZERO) > 0) {
            recordTx(w.getId(), userId, "UNFREEZE_REFUND", diff, before, after, taskId, null,
                    "任务预冻差额自动退回");
        } else if (diff.compareTo(BigDecimal.ZERO) < 0) {
            recordTx(w.getId(), userId, "CONSUME", diff, before, after, taskId, null,
                    "任务实耗超出预估补扣差额");
        }
        return w;
    }

    /**
     * 任务失败全额解冻退回。
     */
    @Transactional(rollbackFor = Exception.class)
    public void refundTask(Long userId, Long taskId, BigDecimal frozenCny, String reason) {
        if (frozenCny == null || frozenCny.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        BigDecimal frozen = frozenCny.setScale(6, RoundingMode.HALF_UP);
        UserWallet w = lockWalletForUpdate(userId);
        BigDecimal before = w.getBalanceCny();
        BigDecimal after = before.add(frozen).setScale(6, RoundingMode.HALF_UP);
        w.setFrozenCny(w.getFrozenCny().subtract(frozen).max(BigDecimal.ZERO).setScale(6, RoundingMode.HALF_UP));
        w.setBalanceCny(after);
        walletMapper.updateById(w);
        recordTx(w.getId(), userId, "UNFREEZE_REFUND", frozen, before, after, taskId, null,
                "任务失败全额退款：" + reason);
    }

    @Transactional(rollbackFor = Exception.class)
    public void setAllowOverdraft(Long userId, boolean allow) {
        UserWallet w = lockWalletForUpdate(userId);
        w.setAllowOverdraft(allow ? 1 : 0);
        walletMapper.updateById(w);
    }

    public Page<WalletTx> listTransactions(Long userId, String txType, int page, int size) {
        LambdaQueryWrapper<WalletTx> qw = new LambdaQueryWrapper<WalletTx>()
                .eq(userId != null, WalletTx::getUserId, userId)
                .eq(txType != null && !txType.isBlank(), WalletTx::getTxType, txType)
                .orderByDesc(WalletTx::getCreatedAt);
        return txMapper.selectPage(new Page<>(page, size), qw);
    }

    private WalletTx recordTx(Long walletId, Long userId, String txType, BigDecimal amount,
                              BigDecimal before, BigDecimal after, Long refTaskId, Long operatorId, String remark) {
        WalletTx tx = new WalletTx();
        tx.setTxNo("WTX-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        tx.setWalletId(walletId);
        tx.setUserId(userId);
        tx.setTxType(txType);
        tx.setAmountCny(amount);
        tx.setBalanceBefore(before);
        tx.setBalanceAfter(after);
        tx.setRefTaskId(refTaskId);
        tx.setOperatorUserId(operatorId);
        tx.setRemark(remark);
        tx.setCreatedAt(LocalDateTime.now());
        txMapper.insert(tx);
        return tx;
    }
}
