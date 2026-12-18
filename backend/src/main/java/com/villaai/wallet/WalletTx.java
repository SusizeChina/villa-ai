package com.villaai.wallet;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("wallet_tx")
public class WalletTx {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String txNo;
    private Long walletId;
    private Long userId;
    private String txType; // RECHARGE | GIFT | FREEZE | CONSUME | UNFREEZE_REFUND | ADJUST
    private BigDecimal amountCny;
    private BigDecimal balanceBefore;
    private BigDecimal balanceAfter;
    private Long refTaskId;
    private Long operatorUserId;
    private String remark;
    private LocalDateTime createdAt;
}
