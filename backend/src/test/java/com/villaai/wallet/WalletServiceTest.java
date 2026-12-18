package com.villaai.wallet;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.villaai.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WalletServiceTest {

    @Mock
    private UserWalletMapper walletMapper;

    @Mock
    private WalletTxMapper txMapper;

    @InjectMocks
    private WalletService walletService;

    private UserWallet wallet;

    @BeforeEach
    void setUp() {
        wallet = new UserWallet();
        wallet.setId(5001L);
        wallet.setUserId(1001L);
        wallet.setBalanceCny(new BigDecimal("1.000000"));
        wallet.setFrozenCny(new BigDecimal("0.000000"));
        wallet.setTotalRechargedCny(new BigDecimal("10.000000"));
        wallet.setTotalConsumedCny(new BigDecimal("9.000000"));
        wallet.setAllowOverdraft(0);
        wallet.setVersion(1);
    }

    @Test
    void freezeForTask_rejectsWhenInsufficientBalanceAndNoOverdraft() {
        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> walletService.freezeForTask(1001L, 9001L, new BigDecimal("1.50")));
        assertTrue(ex.getMessage().contains("余额不足"));
        verify(walletMapper, never()).updateById(any(UserWallet.class));
        verify(txMapper, never()).insert(any(WalletTx.class));
    }

    @Test
    void freezeForTask_succeedsWhenOverdraftAllowed() {
        wallet.setAllowOverdraft(1);
        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet);
        when(walletMapper.updateById(any(UserWallet.class))).thenReturn(1);

        walletService.freezeForTask(1001L, 9001L, new BigDecimal("2.50"));

        assertEquals(new BigDecimal("-1.500000"), wallet.getBalanceCny());
        assertEquals(new BigDecimal("2.500000"), wallet.getFrozenCny());
        verify(txMapper, times(1)).insert(any(WalletTx.class));
    }

    @Test
    void freezeForTask_retriesOnOptimisticLockConflictAndSucceeds() {
        UserWallet secondRead = new UserWallet();
        secondRead.setId(5001L);
        secondRead.setUserId(1001L);
        secondRead.setBalanceCny(new BigDecimal("1.000000"));
        secondRead.setFrozenCny(new BigDecimal("0.000000"));
        secondRead.setTotalRechargedCny(new BigDecimal("10.000000"));
        secondRead.setTotalConsumedCny(new BigDecimal("9.000000"));
        secondRead.setAllowOverdraft(0);
        secondRead.setVersion(2);

        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet, secondRead);
        // 首次乐观锁更新冲突返回 0，第二次重试成功返回 1
        when(walletMapper.updateById(any(UserWallet.class))).thenReturn(0, 1);

        walletService.freezeForTask(1001L, 9001L, new BigDecimal("0.80"));

        assertEquals(new BigDecimal("0.200000"), secondRead.getBalanceCny());
        assertEquals(new BigDecimal("0.800000"), secondRead.getFrozenCny());
        verify(walletMapper, times(2)).updateById(any(UserWallet.class));

        ArgumentCaptor<WalletTx> txCap = ArgumentCaptor.forClass(WalletTx.class);
        verify(txMapper, times(1)).insert(txCap.capture());
        assertEquals("FREEZE", txCap.getValue().getTxType());
        assertEquals(new BigDecimal("-0.800000"), txCap.getValue().getAmountCny());
    }

    @Test
    void settleTask_refundsExcessFrozenAmountAccurately() {
        wallet.setBalanceCny(new BigDecimal("0.200000"));
        wallet.setFrozenCny(new BigDecimal("0.800000"));
        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet);
        when(walletMapper.updateById(any(UserWallet.class))).thenReturn(1);

        // 预冻 0.80，实际消耗 0.112，应退回 0.688，最终可用余额 0.888000
        UserWallet settled = walletService.settleTask(1001L, 9001L,
                new BigDecimal("0.800000"), new BigDecimal("0.112000"));

        assertEquals(new BigDecimal("0.888000"), settled.getBalanceCny());
        assertEquals(new BigDecimal("0.000000"), settled.getFrozenCny());
        assertEquals(new BigDecimal("9.112000"), settled.getTotalConsumedCny());

        ArgumentCaptor<WalletTx> cap = ArgumentCaptor.forClass(WalletTx.class);
        verify(txMapper, times(2)).insert(cap.capture());
        List<WalletTx> txs = cap.getAllValues();
        assertEquals("CONSUME", txs.get(0).getTxType());
        assertEquals("UNFREEZE_REFUND", txs.get(1).getTxType());
        assertEquals(new BigDecimal("0.688000"), txs.get(1).getAmountCny());
    }

    @Test
    void settleTask_chargesExtraWhenActualExceedsFrozen() {
        wallet.setBalanceCny(new BigDecimal("0.900000"));
        wallet.setFrozenCny(new BigDecimal("0.100000"));
        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet);
        when(walletMapper.updateById(any(UserWallet.class))).thenReturn(1);

        UserWallet settled = walletService.settleTask(1001L, 9002L,
                new BigDecimal("0.100000"), new BigDecimal("0.150000"));

        assertEquals(new BigDecimal("0.850000"), settled.getBalanceCny());
        assertEquals(new BigDecimal("0.000000"), settled.getFrozenCny());
        verify(txMapper, times(2)).insert(any(WalletTx.class));
    }

    @Test
    void refundTask_restoresFullFrozenAmountOnFailure() {
        wallet.setBalanceCny(new BigDecimal("0.200000"));
        wallet.setFrozenCny(new BigDecimal("0.800000"));
        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet);
        when(walletMapper.updateById(any(UserWallet.class))).thenReturn(1);

        walletService.refundTask(1001L, 9003L, new BigDecimal("0.800000"), "FFmpeg timeout");

        assertEquals(new BigDecimal("1.000000"), wallet.getBalanceCny());
        assertEquals(new BigDecimal("0.000000"), wallet.getFrozenCny());

        ArgumentCaptor<WalletTx> cap = ArgumentCaptor.forClass(WalletTx.class);
        verify(txMapper, times(1)).insert(cap.capture());
        assertEquals("UNFREEZE_REFUND", cap.getValue().getTxType());
        assertEquals(new BigDecimal("0.800000"), cap.getValue().getAmountCny());
    }

    @Test
    void recharge_updatesTotalsAndRejectsZeroAmount() {
        assertThrows(BusinessException.class,
                () -> walletService.recharge(1001L, "RECHARGE", BigDecimal.ZERO, 1L, "zero"));

        when(walletMapper.selectOne(any(Wrapper.class))).thenReturn(wallet);
        when(walletMapper.updateById(any(UserWallet.class))).thenReturn(1);

        WalletTx tx = walletService.recharge(1001L, "RECHARGE", new BigDecimal("200.00"), 1L, "首充");

        assertEquals(new BigDecimal("201.000000"), wallet.getBalanceCny());
        assertEquals(new BigDecimal("210.000000"), wallet.getTotalRechargedCny());
        assertEquals("RECHARGE", tx.getTxType());
        assertEquals(new BigDecimal("1.000000"), tx.getBalanceBefore());
        assertEquals(new BigDecimal("201.000000"), tx.getBalanceAfter());
    }
}
