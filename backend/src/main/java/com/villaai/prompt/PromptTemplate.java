package com.villaai.prompt;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("prompt_template")
public class PromptTemplate {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String templateCode;
    private String name;
    private String description;
    private String engineType; // FFMPEG_MASHUP | AI_VIDEO_API
    private Long llmModelId;
    @TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private Long videoModelId;
    private String ttsVoiceCode;
    private String systemPrompt;
    private String variablesSchema;
    private String renderConfigJson;
    private BigDecimal estimatedCostCny;
    private String status; // PUBLISHED | DRAFT | ARCHIVED
    private Integer usageCount;
    private Long createdBy;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
