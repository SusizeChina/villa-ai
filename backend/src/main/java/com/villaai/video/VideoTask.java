package com.villaai.video;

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
@TableName("video_task")
public class VideoTask {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String taskNo;
    private String batchId;
    private Integer batchIndex;
    private Long userId;
    private Long templateId;
    private String engineType; // FFMPEG_MASHUP | AI_VIDEO_API
    private String complexity;
    private BigDecimal renderFeeCny;
    private String assetIdsJson;
    private String variablesJson;
    private Integer dedupEnabled;
    private String status; // PENDING | SCRIPT_GEN | VOICE_GEN | RENDERING | COMPLETED | FAILED
    private Integer progressPct;
    private String statusMessage;
    private String generatedTitle;
    private String generatedCaption;
    private String generatedHashtags;
    private String externalJobId;
    private String outputStorageType;
    private String outputStoragePath;
    private Long outputFileSize;
    private BigDecimal outputDurationSec;
    private String outputMd5;
    private String fileStatus; // NONE | AVAILABLE | EXPIRED | DELETED
    private LocalDateTime expiresAt;
    private BigDecimal frozenCny;
    private Integer totalPromptTokens;
    private Integer totalCompTokens;
    private BigDecimal totalCostCny;
    private BigDecimal totalBilledCny;
    private Integer durationMs;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    private LocalDateTime completedAt;
    @TableLogic
    private Integer deleted;
}
