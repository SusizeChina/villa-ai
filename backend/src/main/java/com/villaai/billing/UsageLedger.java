package com.villaai.billing;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("usage_ledger")
public class UsageLedger {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long taskId;
    private Long userId;
    private Long providerId;
    private Long modelId;
    private String providerCodeSnapshot;
    private String modelCodeSnapshot;
    private String callStage;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer totalTokens;
    private BigDecimal videoSeconds;
    private Integer ttsChars;
    private BigDecimal inputPriceSnapshot;
    private BigDecimal outputPriceSnapshot;
    private BigDecimal unitPriceSnapshot;
    private BigDecimal multiplierSnapshot;
    private BigDecimal costCny;
    private BigDecimal billedCny;
    private Integer latencyMs;
    private Integer success;
    private String errorMessage;
    private LocalDateTime createdAt;
}
