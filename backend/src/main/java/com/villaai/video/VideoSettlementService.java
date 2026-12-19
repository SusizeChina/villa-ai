package com.villaai.video;

import com.villaai.billing.UsageLedger;
import com.villaai.billing.mapper.UsageLedgerMapper;
import com.villaai.video.mapper.VideoTaskMapper;
import com.villaai.wallet.UserWallet;
import com.villaai.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class VideoSettlementService {
    private final VideoTaskMapper tasks;
    private final UsageLedgerMapper ledger;
    private final WalletService wallets;

    @Transactional
    public UserWallet complete(VideoTask task) {
        BigDecimal fee = task.getRenderFeeCny() == null ? BigDecimal.ZERO : task.getRenderFeeCny();
        task.setTotalBilledCny(task.getTotalBilledCny().add(fee));
        if (tasks.updateById(task) != 1) throw new IllegalStateException("任务结算失败");
        if (fee.signum() > 0) {
            UsageLedger entry = new UsageLedger();
            entry.setTaskId(task.getId());
            entry.setUserId(task.getUserId());
            entry.setProviderId(0L);
            entry.setModelId(0L);
            entry.setProviderCodeSnapshot("local");
            entry.setModelCodeSnapshot("ffmpeg-" + task.getComplexity());
            entry.setCallStage("VIDEO_RENDER");
            entry.setVideoSeconds(task.getOutputDurationSec());
            entry.setUnitPriceSnapshot(fee);
            entry.setCostCny(BigDecimal.ZERO);
            entry.setBilledCny(fee);
            entry.setSuccess(1);
            entry.setCreatedAt(LocalDateTime.now());
            ledger.insert(entry);
        }
        return wallets.settleTask(task.getUserId(), task.getId(), task.getFrozenCny(), task.getTotalBilledCny());
    }

    @Transactional
    public void fail(VideoTask task) {
        tasks.updateById(task);
        wallets.refundTask(task.getUserId(), task.getId(), task.getFrozenCny(), task.getStatusMessage());
    }
}
