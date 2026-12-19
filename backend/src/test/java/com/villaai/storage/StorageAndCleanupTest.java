package com.villaai.storage;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.auth.AuthService;
import com.villaai.auth.mapper.SysUserMapper;
import com.villaai.common.HmacSigner;
import com.villaai.config.AppProperties;
import com.villaai.prompt.mapper.PromptTemplateMapper;
import com.villaai.sms.AliyunSmsService;
import com.villaai.system.SystemSettingService;
import com.villaai.video.AiVideoApiEngine;
import com.villaai.video.FfmpegMashupEngine;
import com.villaai.video.VideoTask;
import com.villaai.video.VideoTaskOrchestrator;
import com.villaai.video.mapper.MediaAssetMapper;
import com.villaai.video.mapper.VideoTaskMapper;
import com.villaai.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StorageAndCleanupTest {

    @Mock private VideoTaskMapper taskMapper;
    @Mock private MediaAssetMapper assetMapper;
    @Mock private PromptTemplateMapper templateMapper;
    @Mock private SysUserMapper userMapper;
    @Mock private AuthService authService;
    @Mock private WalletService walletService;
    @Mock private FfmpegMashupEngine ffmpegEngine;
    @Mock private AiVideoApiEngine videoApiEngine;
    @Mock private SystemSettingService settingService;
    @Mock private AliyunSmsService smsService;
    @Mock private StringRedisTemplate redis;

    @TempDir
    Path tempDir;

    @Test
    void localStorage_blocksPathTraversalAndComputesHashes() throws Exception {
        AppProperties props = new AppProperties();
        props.getStorage().setLocalRoot(tempDir.toString());
        props.getCrypto().setFileSignSecret("storage-test-hmac-secret");
        HmacSigner signer = new HmacSigner(props);
        LocalFileStorageService storage = new LocalFileStorageService(props, signer);

        // 目录穿越拦截
        assertThrows(SecurityException.class, () -> storage.resolveLocalPath("../../etc/passwd"));

        // 写入、哈希校验、磁盘统计与删除全生命周期
        byte[] content = "villa-mp4-binary-sample".getBytes(StandardCharsets.UTF_8);
        StorageService.StoredFile stored = storage.store("temp/20261217/VID-TEST.mp4", new ByteArrayInputStream(content));
        assertEquals("LOCAL", stored.storageType());
        assertEquals(content.length, stored.fileSizeBytes());
        assertEquals(64, stored.sha256().length());
        assertEquals(32, stored.md5().length());
        assertTrue(storage.exists(stored.storagePath()));
        assertTrue(storage.calculateUsedBytes("temp") >= content.length);

        // 临时签名链接过期与篡改校验
        long futureExp = Instant.now().getEpochSecond() + 3600;
        long pastExp = Instant.now().getEpochSecond() - 60;
        assertTrue(storage.createSignedMobileLandingUrl(9001L, futureExp)
                .startsWith("https://villa.lihq.chat/download?taskId=9001&"));
        String validSig = signer.sign("temp:9001:" + futureExp);
        assertTrue(storage.verifySignedTempToken(9001L, futureExp, validSig));
        assertFalse(storage.verifySignedTempToken(9002L, futureExp, validSig));
        assertFalse(storage.verifySignedTempToken(9001L, pastExp, signer.sign("temp:9001:" + pastExp)));

        assertTrue(storage.delete(stored.storagePath()));
        assertFalse(storage.exists(stored.storagePath()));
    }

    @Test
    void executeCleanupNow_deletesExpiredVideoFileAndMarksStatusExpired() throws Exception {
        AppProperties props = new AppProperties();
        props.getStorage().setLocalRoot(tempDir.toString());
        props.getCrypto().setFileSignSecret("storage-test-hmac-secret");
        LocalFileStorageService storage = new LocalFileStorageService(props, new HmacSigner(props));

        byte[] dummyVideo = new byte[1024 * 512]; // 0.5 MB
        StorageService.StoredFile stored = storage.store("temp/20261216/VID-EXPIRED.mp4", new ByteArrayInputStream(dummyVideo));
        storage.store(stored.storagePath() + VideoPreviewService.COVER, new ByteArrayInputStream(dummyVideo));
        storage.store(stored.storagePath() + VideoPreviewService.PREVIEW, new ByteArrayInputStream(dummyVideo));
        assertTrue(storage.exists(stored.storagePath()));

        VideoTask expiredTask = new VideoTask();
        expiredTask.setId(9099L);
        expiredTask.setTaskNo("VID-EXPIRED");
        expiredTask.setFileStatus("AVAILABLE");
        expiredTask.setOutputStoragePath(stored.storagePath());
        expiredTask.setOutputFileSize((long) dummyVideo.length);
        expiredTask.setExpiresAt(LocalDateTime.now().minusHours(2));

        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(List.of(expiredTask));

        VideoTaskOrchestrator orchestrator = new VideoTaskOrchestrator(
                taskMapper, assetMapper, templateMapper, userMapper, authService, walletService,
                ffmpegEngine, videoApiEngine, storage, settingService, smsService, redis, props, new ObjectMapper(), org.mockito.Mockito.mock(com.villaai.prompt.PromptTemplateService.class), mock(com.villaai.video.VideoSettlementService.class));
        orchestrator.init();

        Map<String, Object> report = orchestrator.executeCleanupNow();

        assertEquals(1, report.get("cleanedCount"));
        assertEquals(0.5, (Double) report.get("freedMb"), 0.01);
        assertFalse(storage.exists(stored.storagePath()), "AC-10: Expired temp file must be physically removed");
        assertFalse(storage.exists(stored.storagePath() + VideoPreviewService.COVER));
        assertFalse(storage.exists(stored.storagePath() + VideoPreviewService.PREVIEW));
        assertEquals("EXPIRED", expiredTask.getFileStatus());
        verify(taskMapper, times(1)).updateById(expiredTask);
    }

    @Test
    void pollPendingTasks_recoversOrphanedPendingTasksWithoutDoubleDispatch() throws Exception {
        AppProperties props = new AppProperties();
        props.getStorage().setLocalRoot(tempDir.toString());
        props.getCrypto().setFileSignSecret("storage-test-hmac-secret");
        LocalFileStorageService storage = new LocalFileStorageService(props, new HmacSigner(props));

        VideoTask pending = new VideoTask();
        pending.setId(9101L);
        pending.setTaskNo("VID-STUCK-01");
        pending.setStatus("PENDING");
        pending.setEngineType("FFMPEG_MASHUP");
        pending.setUpdatedAt(LocalDateTime.now().minusSeconds(20));

        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(List.of(pending));
        // 让 executeTask 查到已取消状态快速退出，仅测调度捞起逻辑
        when(taskMapper.selectById(9101L)).thenReturn(null);

        VideoTaskOrchestrator orchestrator = new VideoTaskOrchestrator(
                taskMapper, assetMapper, templateMapper, userMapper, authService, walletService,
                ffmpegEngine, videoApiEngine, storage, settingService, smsService, redis, props, new ObjectMapper(), org.mockito.Mockito.mock(com.villaai.prompt.PromptTemplateService.class), mock(com.villaai.video.VideoSettlementService.class));
        orchestrator.init();

        int recovered = orchestrator.pollPendingTasks();
        assertEquals(1, recovered, "DB poller must recover orphaned PENDING tasks");
        verify(taskMapper, timeout(2000)).selectById(9101L);
    }
}
