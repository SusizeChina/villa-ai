package com.villaai.storage;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.audit.AuditLog;
import com.villaai.common.ApiResponse;
import com.villaai.common.BusinessException;
import com.villaai.video.VideoTask;
import com.villaai.video.VideoTaskOrchestrator;
import com.villaai.video.mapper.VideoTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class TempFileController {
    private final LocalFileStorageService storageService;
    private final VideoTaskMapper taskMapper;
    private final VideoPreviewService previews;
    private final VideoTaskOrchestrator orchestrator;
    private final ObjectMapper objectMapper;

    /**
     * 带 HMAC 签名的免登录临时 MP4 播放/下载接口（Spring FileSystemResource 原生支持 HTTP Range 拖动播放）。
     */
    @GetMapping("/files/temp/{taskId}")
    public ResponseEntity<Resource> downloadTempVideo(
            @PathVariable Long taskId,
            @RequestParam long exp,
            @RequestParam String sig,
            @RequestParam(defaultValue = "original") String variant,
            @RequestParam(defaultValue = "false") boolean attachment) {
        if (!storageService.verifySignedTempToken(taskId, exp, sig)) {
            throw BusinessException.forbidden("临时下载链接已过期或签名无效");
        }
        VideoTask task = taskMapper.selectById(taskId);
        if (task == null || !"AVAILABLE".equals(task.getFileStatus()) || task.getOutputStoragePath() == null) {
            throw BusinessException.notFound("该临时视频已过期并被系统自动清理");
        }
        Path path = storageService.resolveLocalPath(task.getOutputStoragePath());
        if (!Files.exists(path)) {
            throw BusinessException.notFound("临时视频文件不存在或已被清理");
        }
        if (!attachment && ("cover".equals(variant) || "preview".equals(variant))) {
            boolean cover = "cover".equals(variant);
            try {
                Path derived = previews.render(path, cover);
                return ResponseEntity.ok().header(HttpHeaders.ACCEPT_RANGES, "bytes")
                        .header(HttpHeaders.CACHE_CONTROL, "private, no-cache")
                        .contentType(cover ? MediaType.IMAGE_JPEG : MediaType.parseMediaType("video/mp4"))
                        .body(new FileSystemResource(derived));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return ResponseEntity.status(503).build();
            } catch (java.io.IOException e) {
                return ResponseEntity.status(503).build();
            }
        }
        Resource resource = new FileSystemResource(path);
        String disp = (attachment ? "attachment" : "inline") + "; filename=\"" + task.getTaskNo() + ".mp4\"";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .contentType(MediaType.parseMediaType("video/mp4"))
                .body(resource);
    }

    /**
     * 手机扫码落地页元数据接口（免登录，严格校验 HMAC 签名）。
     */
    @GetMapping("/api/v1/public/download/meta")
    public ApiResponse<Map<String, Object>> mobileDownloadMeta(
            @RequestParam Long taskId,
            @RequestParam long exp,
            @RequestParam String sig) {
        if (!storageService.verifySignedTempToken(taskId, exp, sig)) {
            throw BusinessException.forbidden("二维码链接已过期或签名无效");
        }
        VideoTask task = taskMapper.selectById(taskId);
        if (task == null || !"AVAILABLE".equals(task.getFileStatus())) {
            throw BusinessException.notFound("该视频已超过 24 小时临时保留期，已被服务端自动清理");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", task.getId());
        m.put("taskNo", task.getTaskNo());
        m.put("title", task.getGeneratedTitle());
        m.put("caption", task.getGeneratedCaption());
        try {
            m.put("hashtags", task.getGeneratedHashtags() != null ? objectMapper.readTree(task.getGeneratedHashtags()) : List.of());
        } catch (Exception e) {
            m.put("hashtags", List.of());
        }
        m.put("durationSec", task.getOutputDurationSec());
        m.put("fileSize", task.getOutputFileSize());
        m.put("expiresAt", task.getExpiresAt());
        String basePath = "/files/temp/" + taskId + "?exp=" + exp + "&sig=" + sig;
        m.put("streamUrl", basePath);
        m.put("downloadUrl", basePath + "&attachment=true");
        return ApiResponse.ok(m);
    }

    @GetMapping("/api/v1/admin/files/storage-stats")
    @PreAuthorize("hasAuthority('storage:manage')")
    public ApiResponse<Map<String, Object>> storageStats() {
        long tempBytes = storageService.calculateUsedBytes("temp");
        long assetBytes = storageService.calculateUsedBytes("assets");
        long availableVideos = taskMapper.selectCount(new LambdaQueryWrapper<VideoTask>()
                .eq(VideoTask::getFileStatus, "AVAILABLE"));
        long expiredWaiting = taskMapper.selectCount(new LambdaQueryWrapper<VideoTask>()
                .eq(VideoTask::getFileStatus, "AVAILABLE")
                .le(VideoTask::getExpiresAt, LocalDateTime.now()));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("storageType", storageService.getStorageType());
        res.put("tempUsedMb", Math.round(tempBytes / 1024.0 / 1024.0 * 100.0) / 100.0);
        res.put("assetsUsedMb", Math.round(assetBytes / 1024.0 / 1024.0 * 100.0) / 100.0);
        res.put("availableTempVideos", availableVideos);
        res.put("expiredPendingCleanup", expiredWaiting);
        return ApiResponse.ok(res);
    }

    @PostMapping("/api/v1/admin/files/cleanup-expired")
    @PreAuthorize("hasAuthority('storage:manage')")
    @AuditLog(module = "STORAGE", action = "MANUAL_CLEANUP_EXPIRED")
    public ApiResponse<Map<String, Object>> manualCleanup() {
        return ApiResponse.ok(orchestrator.executeCleanupNow());
    }
}
