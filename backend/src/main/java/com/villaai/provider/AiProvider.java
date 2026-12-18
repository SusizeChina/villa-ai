package com.villaai.provider;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_provider")
public class AiProvider {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String providerCode;
    private String displayName;
    private String category;
    private String protocol;
    private String baseUrl;
    private String apiKeyEncrypted;
    private String apiKeyMasked;
    private String applyKeyUrl;
    private Integer enabled;
    private String lastTestStatus;
    private Integer lastTestLatency;
    private String lastTestMessage;
    private LocalDateTime lastTestedAt;
    private Integer sortOrder;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
