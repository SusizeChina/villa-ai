package com.villaai.video;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.villaai.auth.AuthContext;
import com.villaai.auth.AuthPrincipal;
import com.villaai.billing.BillingService;
import com.villaai.common.ApiResponse;
import com.villaai.common.BusinessException;
import com.villaai.prompt.PromptTemplateService;
import com.villaai.provider.ProviderService;
import com.villaai.storage.LocalFileStorageService;
import com.villaai.video.mapper.VideoTaskMapper;
import com.villaai.wallet.WalletService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RestController
@RequestMapping("/api/v1/studio")
@RequiredArgsConstructor
public class StudioController {
    private final AssetService assetService;
    private final PromptTemplateService promptService;
    private final ProviderService providerService;
    private final VideoTaskOrchestrator orchestrator;
    private final VideoTaskMapper taskMapper;
    private final LocalFileStorageService storageService;
    private final WalletService walletService;
    private final BillingService billingService;

    @PostMapping("/assets/upload")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<List<MediaAsset>> uploadAssets(
            @RequestParam("files") MultipartFile[] files,
            @RequestParam(defaultValue = "PRIVATE") String scope,
            @RequestParam(required = false) String categoryTag) {
        return ApiResponse.ok(assetService.uploadBatch(files, scope, categoryTag, AuthContext.current()));
    }

    @GetMapping("/assets")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<List<MediaAsset>> listAssets(@RequestParam(defaultValue = "ALL") String scope) {
        return ApiResponse.ok(assetService.listAccessible(AuthContext.current(), scope));
    }

    @DeleteMapping("/assets/{assetId}")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<Void> deleteAsset(@PathVariable Long assetId) {
        assetService.deleteAsset(assetId, AuthContext.current());
        return ApiResponse.ok();
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<List<Map<String, Object>>> listPublishedTemplates() {
        return ApiResponse.ok(promptService.listPublishedForUser());
    }

    @GetMapping("/render-profiles")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<List<RenderProfile.Option>> renderProfiles() {
        return ApiResponse.ok(orchestrator.renderProfiles());
    }

    @GetMapping("/models")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<List<Map<String, Object>>> listAvailableModels() {
        return ApiResponse.ok(providerService.listAvailableModelsForStudio());
    }

    @PostMapping("/tasks")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<Map<String, Object>> submitBatch(@RequestBody VideoTaskOrchestrator.SubmitBatchReq req) {
        return ApiResponse.ok(orchestrator.submitBatch(AuthContext.current().getUserId(), req));
    }

    @GetMapping("/tasks")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<Page<Map<String, Object>>> listTasks(
            @RequestParam(required = false) String batchId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(orchestrator.listUserTasks(AuthContext.current().getUserId(), batchId, page, size));
    }

    @PostMapping("/tasks/{taskId}/retry")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<Void> retry(@PathVariable Long taskId) {
        AuthPrincipal user = AuthContext.current();
        orchestrator.retryTask(taskId, user.getUserId(), user.isAdmin());
        return ApiResponse.ok();
    }

    @PostMapping("/tasks/batch-zip")
    @PreAuthorize("hasAuthority('studio:use')")
    public void downloadBatchZip(@RequestBody Map<String, List<Long>> body, HttpServletResponse response) throws IOException {
        AuthPrincipal user = AuthContext.current();
        List<Long> taskIds = body.get("taskIds");
        if (taskIds == null || taskIds.isEmpty()) {
            throw new BusinessException("请选择需要打包下载的成片");
        }
        List<VideoTask> tasks = taskMapper.selectBatchIds(taskIds);
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", "attachment; filename=\"villa-ai-videos.zip\"");

        try (ZipOutputStream zos = new ZipOutputStream(response.getOutputStream())) {
            for (VideoTask t : tasks) {
                if (!user.isAdmin() && !user.getUserId().equals(t.getUserId())) continue;
                if (!"AVAILABLE".equals(t.getFileStatus()) || t.getOutputStoragePath() == null) continue;
                Path file = storageService.resolveLocalPath(t.getOutputStoragePath());
                if (!Files.exists(file)) continue;
                zos.putNextEntry(new ZipEntry(t.getTaskNo() + ".mp4"));
                Files.copy(file, zos);
                zos.closeEntry();
            }
            zos.finish();
        }
    }

    @GetMapping("/usage/summary")
    @PreAuthorize("hasAuthority('studio:use')")
    public ApiResponse<Map<String, Object>> usageSummary(@RequestParam(defaultValue = "30") int days) {
        Long uid = AuthContext.current().getUserId();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("wallet", walletService.getOrCreateWallet(uid));
        out.put("overview", billingService.getAdminOverview(days, null, uid));
        out.put("walletTransactions", walletService.listTransactions(uid, null, 1, 20));
        return ApiResponse.ok(out);
    }
}
