package com.villaai.video;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.auth.AuthService;
import com.villaai.auth.SysUser;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.common.BusinessException;
import com.villaai.config.AppProperties;
import com.villaai.prompt.PromptTemplate;
import com.villaai.prompt.mapper.PromptTemplateMapper;
import com.villaai.sms.AliyunSmsService;
import com.villaai.storage.LocalFileStorageService;
import com.villaai.storage.VideoPreviewService;
import com.villaai.system.SystemSettingService;
import com.villaai.video.mapper.MediaAssetMapper;
import com.villaai.video.mapper.VideoTaskMapper;
import com.villaai.wallet.UserWallet;
import com.villaai.wallet.WalletService;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoTaskOrchestrator {
    private final VideoTaskMapper taskMapper;
    private final MediaAssetMapper assetMapper;
    private final PromptTemplateMapper templateMapper;
    private final SysUserMapper userMapper;
    private final AuthService authService;
    private final WalletService walletService;
    private final FfmpegMashupEngine ffmpegEngine;
    private final AiVideoApiEngine videoApiEngine;
    private final LocalFileStorageService storageService;
    private final SystemSettingService settingService;
    private final AliyunSmsService smsService;
    private final StringRedisTemplate redis;
    private final AppProperties props;
    private final ObjectMapper objectMapper;
    private final com.villaai.prompt.PromptTemplateService promptService;
    private final VideoSettlementService settlement;

    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final Set<Long> activeTaskIds = ConcurrentHashMap.newKeySet();
    private Semaphore renderSemaphore;

    @PostConstruct
    public void init() {
        int maxConc = Math.max(1, props.getVideo().getFfmpegMaxConcurrency());
        this.renderSemaphore = new Semaphore(maxConc);
    }

    public List<RenderProfile.Option> renderProfiles() {
        return RenderProfile.options(props.getVideo());
    }

    private List<MediaAsset> resolveAssets(Long userId, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        if (ids.size() > 12 || ids.stream().anyMatch(Objects::isNull) || new HashSet<>(ids).size() != ids.size()) {
            throw new BusinessException("请选 1 到 12 个不同的图片或视频");
        }
        List<MediaAsset> assets = assetMapper.selectBatchIds(ids);
        if (assets.size() != ids.size() || assets.stream().anyMatch(a ->
                (!userId.equals(a.getOwnerUserId()) && !"SHARED".equals(a.getScope()))
                        || !("IMAGE".equals(a.getMediaType()) || "VIDEO".equals(a.getMediaType())))) {
            throw new BusinessException("所选素材不可用，请重新选择");
        }
        return assets.stream().sorted(Comparator.comparingInt(a -> ids.indexOf(a.getId()))).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submitBatch(Long userId, SubmitBatchReq req) {
        int count = Math.max(1, Math.min(5, req.getCount() != null ? req.getCount() : 1));
        PromptTemplate tpl = templateMapper.selectById(req.getTemplateId());
        if (tpl == null || !"PUBLISHED".equals(tpl.getStatus())) {
            throw new BusinessException("所选预置提示词模板不存在或已下架");
        }
        List<Long> ids = req.getAssetIds() == null ? List.of() : req.getAssetIds();
        resolveAssets(userId, ids);
        RenderProfile profile = RenderProfile.parse(req.getComplexity());
        BigDecimal videoCharge = promptService.planVideo(tpl, req.getLlmModelId(), req.getVideoModelId(),
                Boolean.TRUE.equals(req.getUseLocal()), profile.shots);
        boolean external = "AI_VIDEO_API".equals(tpl.getEngineType());
        BigDecimal fee = external ? BigDecimal.ZERO : renderProfiles().get(profile.ordinal()).feeCny();
        BigDecimal production = external ? videoCharge : fee;
        if (req.getQuotedFeeCny() != null && production.compareTo(req.getQuotedFeeCny()) != 0) {
            throw new BusinessException("生成方案或价格已调整，请刷新后确认费用");
        }
        BigDecimal base = tpl.getEstimatedCostCny() != null ? tpl.getEstimatedCostCny() : new BigDecimal("0.12");
        BigDecimal estPerTask = base.max(BigDecimal.ZERO).add(production);

        // 1. 扣减每日防刷上限
        authService.consumeDailyQuota(userId, count);

        String batchId = UUID.randomUUID().toString();
        List<VideoTask> created = new ArrayList<>();

        try {
            for (int i = 1; i <= count; i++) {
                VideoTask task = new VideoTask();
                task.setTaskNo("VID-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmm"))
                        + "-" + String.format("%02d", i) + UUID.randomUUID().toString().substring(0, 4).toUpperCase());
                task.setBatchId(batchId);
                task.setBatchIndex(i);
                task.setUserId(userId);
                task.setTemplateId(tpl.getId());
                task.setEngineType(tpl.getEngineType());
                task.setAssetIdsJson(objectMapper.writeValueAsString(ids));
                task.setComplexity(profile.name());
                task.setRenderFeeCny(fee);
                Map<String, String> varsToSave = new LinkedHashMap<>();
                if (req.getVariables() != null) {
                    varsToSave.putAll(req.getVariables());
                }
                varsToSave.remove("_videoQuote");
                if (external) varsToSave.put("_videoQuote", videoCharge.toPlainString());
                varsToSave.put("_llmModelId", tpl.getLlmModelId().toString());
                varsToSave.remove("_videoModelId");
                if (tpl.getVideoModelId() != null) varsToSave.put("_videoModelId", tpl.getVideoModelId().toString());
                task.setVariablesJson(objectMapper.writeValueAsString(varsToSave));
                task.setDedupEnabled(Boolean.FALSE.equals(req.getDedupEnabled()) ? 0 : 1);
                task.setStatus("PENDING");
                task.setProgressPct(5);
                task.setStatusMessage("任务已进入队列，等待云端执行...");
                task.setFileStatus("NONE");
                task.setFrozenCny(estPerTask);
                task.setTotalPromptTokens(0);
                task.setTotalCompTokens(0);
                task.setTotalCostCny(BigDecimal.ZERO);
                task.setTotalBilledCny(BigDecimal.ZERO);
                taskMapper.insert(task);

                // 2. 乐观锁预冻结钱包估算金额
                walletService.freezeForTask(userId, task.getId(), estPerTask);
                created.add(task);
            }
            templateMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<PromptTemplate>()
                    .eq(PromptTemplate::getId, tpl.getId()).setSql("usage_count = usage_count + " + count));
        } catch (Exception e) {
            authService.releaseDailyQuota(userId, count);
            throw e instanceof BusinessException be ? be : new BusinessException("提交生成任务失败：" + e.getMessage());
        }

        // 3. 必须在数据库事务 COMMIT 之后再投递给虚拟线程，避免子线程查不到未提交的 video_task 记录
        List<Long> taskIds = created.stream().map(VideoTask::getId).toList();
        dispatchAfterCommit(taskIds);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("batchId", batchId);
        res.put("count", created.size());
        res.put("estimatedTotalCny", estPerTask.multiply(BigDecimal.valueOf(count)));
        res.put("tasks", created.stream().map(this::toTaskView).toList());
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public void retryTask(Long taskId, Long userId, boolean isAdmin) {
        VideoTask task = taskMapper.selectOne(new LambdaQueryWrapper<VideoTask>().eq(VideoTask::getId, taskId).last("FOR UPDATE"));
        if (task == null) throw BusinessException.notFound("任务不存在");
        if (!isAdmin && !task.getUserId().equals(userId)) throw BusinessException.forbidden("无权操作该任务");
        if (!"FAILED".equals(task.getStatus())) throw new BusinessException("仅失败状态的任务允许重试");

        PromptTemplate tpl = templateMapper.selectById(task.getTemplateId());
        if (tpl == null) throw BusinessException.notFound("模板不存在");
        BigDecimal est = task.getFrozenCny();
        walletService.freezeForTask(task.getUserId(), task.getId(), est);

        authService.consumeDailyQuota(task.getUserId(), 1);
        task.setStatus("PENDING");
        task.setProgressPct(5);
        task.setStatusMessage("重新排队执行中...");
        task.setFrozenCny(est);
        taskMapper.updateById(task);
        dispatchAfterCommit(List.of(task.getId()));
    }

    private void dispatchAfterCommit(List<Long> taskIds) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    taskIds.forEach(VideoTaskOrchestrator.this::dispatchAsync);
                }
            });
        } else {
            taskIds.forEach(this::dispatchAsync);
        }
    }

    public boolean dispatchAsync(Long taskId) {
        if (taskId == null || !activeTaskIds.add(taskId)) {
            return false;
        }
        virtualExecutor.submit(() -> executeTask(taskId));
        return true;
    }

    /**
     * 兜底扫表调度（每 10 秒）：捞起服务重启或异常滞留超过 5 秒的 PENDING 任务，杜绝永久卡排队。
     */
    @Scheduled(fixedDelay = 10000, initialDelay = 5000)
    public int pollPendingTasks() {
        List<VideoTask> stuck = taskMapper.selectList(new LambdaQueryWrapper<VideoTask>()
                .eq(VideoTask::getStatus, "PENDING")
                .le(VideoTask::getUpdatedAt, LocalDateTime.now().minusSeconds(5))
                .orderByAsc(VideoTask::getCreatedAt)
                .last("LIMIT 10"));
        int dispatched = 0;
        for (VideoTask t : stuck) {
            if (dispatchAsync(t.getId())) {
                log.info("Recovered pending video task from DB poller: {}", t.getTaskNo());
                dispatched++;
            }
        }
        return dispatched;
    }

    private void executeTask(Long taskId) {
        long startMs = System.currentTimeMillis();
        boolean acquired = false;
        boolean ownsTask = false;
        VideoTask task = null;
        try {
            task = taskMapper.selectById(taskId);
            if (task == null) {
                log.warn("Video task {} not found in DB, skipping execution", taskId);
                return;
            }
            if (!"PENDING".equals(task.getStatus())) {
                return;
            }
            int claimed = taskMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoTask>()
                    .eq(VideoTask::getId,taskId).eq(VideoTask::getStatus,"PENDING").set(VideoTask::getStatus,"SCRIPT_GEN"));
            if (claimed != 1) return;
            ownsTask = true;
            log.info("Starting video task {} (engine={}, user={})", task.getTaskNo(), task.getEngineType(), task.getUserId());
            renderSemaphore.acquire();
            acquired = true;
            PromptTemplate tpl = templateMapper.selectById(task.getTemplateId());
            List<Long> assetIds = objectMapper.readValue(task.getAssetIdsJson(), new TypeReference<>() {});
            List<MediaAsset> assets = resolveAssets(task.getUserId(), assetIds);
            Map<String, String> vars = objectMapper.readValue(task.getVariablesJson(), new TypeReference<>() {});

            FfmpegMashupEngine.EngineOutput out;
            if ("AI_VIDEO_API".equalsIgnoreCase(task.getEngineType())) {
                out = videoApiEngine.execute(task, tpl, assets, vars, (st, pct) -> updateProgress(taskId, st, pct));
            } else {
                out = ffmpegEngine.execute(task, tpl, assets, vars, (st, pct) -> updateProgress(taskId, st, pct));
            }

            int retentionHours = settingService.getInt("temp_video_retention_hours",
                    props.getStorage().getTempVideoRetentionHours());
            task = taskMapper.selectById(taskId);
            task.setStatus("COMPLETED");
            task.setProgressPct(100);
            task.setStatusMessage("生成完成，可立即预览或下载");
            task.setGeneratedTitle(out.title());
            task.setGeneratedCaption(out.caption());
            task.setGeneratedHashtags(objectMapper.writeValueAsString(out.hashtags()));
            task.setOutputStorageType(out.storedFile().storageType());
            task.setOutputStoragePath(out.storedFile().storagePath());
            task.setOutputFileSize(out.storedFile().fileSizeBytes());
            task.setOutputDurationSec(out.durationSec());
            task.setOutputMd5(out.storedFile().md5());
            task.setFileStatus("AVAILABLE");
            task.setExpiresAt(LocalDateTime.now().plusHours(retentionHours));
            task.setTotalPromptTokens(out.promptTokens());
            task.setTotalCompTokens(out.completionTokens());
            task.setTotalCostCny(out.costCny());
            task.setTotalBilledCny(out.billedCny());
            task.setDurationMs((int) (System.currentTimeMillis() - startMs));
            task.setCompletedAt(LocalDateTime.now());
            UserWallet updatedWallet = settlement.complete(task);
            try {
                BigDecimal alertLine = settingService.getDecimal("low_balance_alert_cny", new BigDecimal("5.00"));
                if (updatedWallet.getBalanceCny().compareTo(alertLine) < 0) {
                    SysUser u = userMapper.selectById(task.getUserId());
                    if (u != null) smsService.notifyLowBalance(u.getId(), u.getPhone(), updatedWallet.getBalanceCny());
                }

                // 检测同批次任务是否全部结束，合并只发 1 条完成短信通知
                checkAndNotifyBatchDone(task.getBatchId(), task.getUserId(), retentionHours);
            } catch (Exception notifyError) {
                log.warn("任务已结算，通知发送失败 taskId={}", taskId, notifyError);
            }
        } catch (Throwable e) {
            log.error("Task {} failed: {}", task != null ? task.getTaskNo() : taskId, e.getMessage(), e);
            if (!ownsTask) return;
            VideoTask latest = taskMapper.selectById(taskId);
            if (latest != null && !"COMPLETED".equals(latest.getStatus())) {
                latest.setStatus("FAILED");
                latest.setProgressPct(0);
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                latest.setStatusMessage(msg.length() > 240 ? msg.substring(0, 240) : msg);
                latest.setDurationMs((int) (System.currentTimeMillis() - startMs));
                settlement.fail(latest);
                authService.releaseDailyQuota(latest.getUserId(), 1);
            }
        } finally {
            activeTaskIds.remove(taskId);
            if (acquired) {
                renderSemaphore.release();
            }
        }
    }

    private void updateProgress(Long taskId, String status, int pct) {
        VideoTask t = new VideoTask();
        t.setId(taskId);
        t.setStatus(status);
        t.setProgressPct(pct);
        t.setStatusMessage(switch (status) {
            case "SCRIPT_GEN" -> "正在调用 AI 大模型生成爆款文案与分镜...";
            case "VOICE_GEN" -> "正在生成中文配音并对齐字幕...";
            case "RENDERING" -> "云端视频渲染与防搬运去重处理中...";
            default -> "处理中...";
        });
        taskMapper.updateById(t);
    }

    private void checkAndNotifyBatchDone(String batchId, Long userId, int retentionHours) {
        List<VideoTask> batchTasks = taskMapper.selectList(new LambdaQueryWrapper<VideoTask>().eq(VideoTask::getBatchId, batchId));
        boolean anyRunning = batchTasks.stream().anyMatch(t ->
                !"COMPLETED".equals(t.getStatus()) && !"FAILED".equals(t.getStatus()));
        if (!anyRunning) {
            long successCount = batchTasks.stream().filter(t -> "COMPLETED".equals(t.getStatus())).count();
            if (successCount > 0) {
                String notifyLock = "villa:sms:batchdone:" + batchId;
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(notifyLock, "1", Duration.ofHours(1)))) {
                    SysUser u = userMapper.selectById(userId);
                    if (u != null) {
                        smsService.notifyBatchVideoCompleted(userId, u.getPhone(), (int) successCount, retentionHours);
                    }
                }
            }
        }
    }

    /**
     * 每小时自动扫描并物理删除过期的服务端临时成片，账单与统计流水永久保留。
     */
    @Scheduled(cron = "0 15 * * * ?")
    public Map<String, Object> cleanupExpiredTempFiles() {
        Boolean locked = redis.opsForValue().setIfAbsent("villa:lock:cleanup", "1", Duration.ofMinutes(5));
        if (!Boolean.TRUE.equals(locked)) {
            return Map.of("cleanedCount", 0, "freedMb", 0);
        }
        try {
            return executeCleanupNow();
        } finally {
            redis.delete("villa:lock:cleanup");
        }
    }

    public Map<String, Object> executeCleanupNow() {
        List<VideoTask> expired = taskMapper.selectList(new LambdaQueryWrapper<VideoTask>()
                .eq(VideoTask::getFileStatus, "AVAILABLE")
                .le(VideoTask::getExpiresAt, LocalDateTime.now()));
        int cleaned = 0;
        long freedBytes = 0;
        for (VideoTask t : expired) {
            if (t.getOutputStoragePath() != null) {
                storageService.delete(t.getOutputStoragePath());
                storageService.delete(t.getOutputStoragePath() + VideoPreviewService.COVER);
                storageService.delete(t.getOutputStoragePath() + VideoPreviewService.PREVIEW);
            }
            if (t.getOutputFileSize() != null) freedBytes += t.getOutputFileSize();
            t.setFileStatus("EXPIRED");
            taskMapper.updateById(t);
            cleaned++;
        }
        double freedMb = Math.round(freedBytes / 1024.0 / 1024.0 * 100.0) / 100.0;
        if (cleaned > 0) {
            log.info("Cleaned {} expired temp videos, freed {} MB", cleaned, freedMb);
        }
        return Map.of("cleanedCount", cleaned, "freedMb", freedMb);
    }

    public Page<Map<String, Object>> listUserTasks(Long userId, String batchId, int page, int size) {
        Page<VideoTask> p = taskMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<VideoTask>()
                        .eq(VideoTask::getUserId, userId)
                        .eq(batchId != null && !batchId.isBlank(), VideoTask::getBatchId, batchId)
                        .orderByDesc(VideoTask::getCreatedAt));
        Page<Map<String, Object>> out = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        out.setRecords(p.getRecords().stream().map(this::toTaskView).toList());
        return out;
    }

    public Map<String, Object> toTaskView(VideoTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("taskNo", t.getTaskNo());
        m.put("batchId", t.getBatchId());
        m.put("batchIndex", t.getBatchIndex());
        m.put("engineType", t.getEngineType());
        m.put("complexity", t.getComplexity());
        m.put("renderFeeCny", t.getRenderFeeCny());
        m.put("illustrated", "[]".equals(t.getAssetIdsJson()));
        m.put("status", t.getStatus());
        m.put("progressPct", t.getProgressPct());
        m.put("statusMessage", t.getStatusMessage());
        m.put("generatedTitle", t.getGeneratedTitle());
        m.put("generatedCaption", t.getGeneratedCaption());
        try {
            m.put("generatedHashtags", t.getGeneratedHashtags() != null ? objectMapper.readTree(t.getGeneratedHashtags()) : List.of());
        } catch (Exception e) {
            m.put("generatedHashtags", List.of());
        }
        m.put("outputFileSize", t.getOutputFileSize());
        m.put("outputDurationSec", t.getOutputDurationSec());
        m.put("outputMd5", t.getOutputMd5());
        m.put("fileStatus", t.getFileStatus());
        m.put("expiresAt", t.getExpiresAt());
        m.put("promptTokens", t.getTotalPromptTokens());
        m.put("completionTokens", t.getTotalCompTokens());
        m.put("totalTokens", (t.getTotalPromptTokens() != null ? t.getTotalPromptTokens() : 0)
                + (t.getTotalCompTokens() != null ? t.getTotalCompTokens() : 0));
        m.put("costCny", t.getTotalCostCny());
        m.put("billedCny", t.getTotalBilledCny());
        m.put("createdAt", t.getCreatedAt());

        if ("AVAILABLE".equals(t.getFileStatus()) && t.getExpiresAt() != null && t.getExpiresAt().isAfter(LocalDateTime.now())) {
            long expEpoch = t.getExpiresAt().toEpochSecond(ZoneOffset.ofHours(8));
            String original = storageService.createSignedTempDownloadPath(t.getId(), expEpoch);
            m.put("downloadUrl", original);
            m.put("coverUrl", original + "&variant=cover");
            m.put("previewUrl", original + "&variant=preview");
            m.put("mobileQrUrl", storageService.createSignedMobileLandingUrl(t.getId(), expEpoch));
        }
        return m;
    }

    @Data
    public static class SubmitBatchReq {
        private Long templateId;
        private Long llmModelId;
        private Long videoModelId;
        private List<Long> assetIds;
        private String complexity;
        private Boolean useLocal;
        private BigDecimal quotedFeeCny;
        private Map<String, String> variables;
        private Integer count = 3;
        private Boolean dedupEnabled = true;
    }
}
