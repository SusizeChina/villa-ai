package com.villaai.sms;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("sys_sms_log")
public class SysSmsLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String phone;
    private String scene;
    private String provider;
    private String signName;
    private String templateCode;
    private String templateParams;
    private String aliyunBizId;
    private String aliyunReqId;
    private BigDecimal costCny;
    private String clientIp;
    private String status;
    private String errorMessage;
    private LocalDateTime createdAt;
}
