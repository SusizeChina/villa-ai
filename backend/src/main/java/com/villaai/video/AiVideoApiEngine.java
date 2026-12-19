package com.villaai.video;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.billing.BillingService;
import com.villaai.billing.UsageLedger;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.BusinessException;
import com.villaai.prompt.PromptTemplate;
import com.villaai.prompt.PromptTemplateService;
import com.villaai.provider.AiModel;
import com.villaai.provider.AiProvider;
import com.villaai.provider.LlmGateway;
import com.villaai.provider.LlmResponse;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import com.villaai.storage.LocalFileStorageService;
import com.villaai.storage.StorageService;
import com.villaai.video.mapper.VideoTaskMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.BiConsumer;

/**
 * 引擎 B (AI_VIDEO_API)：
 * LLM 生成电影级运镜提示词与抖音文案 → 异步提交视频大模型 API（支持火山豆包 Seedance、
 * 阿里云通义万相 Wanx、OpenAI Sora / Sub2API 兼容视频端点）→ 虚拟线程轮询 → 拉回服务端临时存储。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiVideoApiEngine {
    private final AiModelMapper modelMapper;
    private final AiProviderMapper providerMapper;
    private final VideoTaskMapper taskMapper;
    private final LlmGateway llmGateway;
    private final BillingService billingService;
    private final LocalFileStorageService storageService;
    private final AesGcmCrypto crypto;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public FfmpegMashupEngine.EngineOutput execute(VideoTask task, PromptTemplate tpl, List<MediaAsset> assets,
                                                   Map<String, String> variables, BiConsumer<String, Integer> progressCallback) {
        Long effectiveLlmModelId = tpl.getLlmModelId();
        Long effectiveVideoModelId = tpl.getVideoModelId();
        if (variables != null) {
            if (variables.get("_llmModelId") != null && !variables.get("_llmModelId").isBlank()) {
                try { effectiveLlmModelId = Long.parseLong(variables.get("_llmModelId").trim()); } catch (NumberFormatException ignored) {}
            }
            if (variables.get("_videoModelId") != null && !variables.get("_videoModelId").isBlank()) {
                try { effectiveVideoModelId = Long.parseLong(variables.get("_videoModelId").trim()); } catch (NumberFormatException ignored) {}
            }
        }
        AiModel llmModel = effectiveLlmModelId != null ? modelMapper.selectById(effectiveLlmModelId) : null;
        AiModel videoModel = effectiveVideoModelId != null ? modelMapper.selectById(effectiveVideoModelId) : null;
        if (videoModel == null) throw new BusinessException("该 AI 图生视频模板未绑定视频生成模型");
        AiProvider videoProvider = providerMapper.selectById(videoModel.getProviderId());
        if (videoProvider == null || videoProvider.getApiKeyEncrypted() == null || videoProvider.getApiKeyEncrypted().isBlank()) {
            throw new BusinessException("视频模型所属厂商 [" + (videoProvider != null ? videoProvider.getDisplayName() : "") + "] 尚未配置 API Key");
        }

        // 1. 先调用文本 LLM 润色视频运镜提示词 + 生成配套抖音标题文案
        progressCallback.accept("SCRIPT_GEN", 18);
        int promptTokens = 0;
        int compTokens = 0;
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal totalBilled = BigDecimal.ZERO;
        ScriptJsonParser.ParsedScript script;

        if (llmModel != null) {
            AiProvider llmProvider = providerMapper.selectById(llmModel.getProviderId());
            if (llmProvider != null && llmProvider.getApiKeyEncrypted() != null && !llmProvider.getApiKeyEncrypted().isBlank()) {
                String rendered = PromptTemplateService.renderPrompt(tpl.getSystemPrompt(), variables);
                LlmResponse llmResp = llmGateway.chat(llmProvider, llmModel, rendered,
                        "请输出包含 video_prompt、douyin_title、hashtags、segments 的严格 JSON。");
                UsageLedger llmLedger = billingService.recordLlmUsage(
                        task.getId(), task.getUserId(), llmProvider, llmModel, "PROMPT_REFINE", llmResp);
                promptTokens = llmResp.promptTokens();
                compTokens = llmResp.completionTokens();
                totalCost = totalCost.add(llmLedger.getCostCny());
                totalBilled = totalBilled.add(llmLedger.getBilledCny());
                script = ScriptJsonParser.parse(objectMapper, llmResp.content(), variables);
            } else {
                script = ScriptJsonParser.parse(objectMapper, "", variables);
            }
        } else {
            script = ScriptJsonParser.parse(objectMapper, "", variables);
        }

        // 读取首张静态别墅效果图（转为 Data URI 以供 I2V 接口消费）
        String firstImageDataUri = null;
        for (MediaAsset a : assets) {
            if ("IMAGE".equalsIgnoreCase(a.getMediaType())) {
                try {
                    Path p = storageService.resolveLocalPath(a.getStoragePath());
                    byte[] bytes = Files.readAllBytes(p);
                    firstImageDataUri = "data:" + a.getMimeType() + ";base64," + Base64.getEncoder().encodeToString(bytes);
                    break;
                } catch (Exception ignored) {}
            }
        }

        // 2. 提交外部视频大模型异步任务
        progressCallback.accept("RENDERING", 35);
        long videoStart = System.currentTimeMillis();
        String apiKey = crypto.decrypt(videoProvider.getApiKeyEncrypted());
        String baseUrl = videoProvider.getBaseUrl().replaceAll("/+$", "");
        String providerCode = videoProvider.getProviderCode().toLowerCase();

        String externalJobId;
        String videoDownloadUrl;
        if (providerCode.contains("doubao") || "VOLC_SEEDANCE".equalsIgnoreCase(videoProvider.getProtocol())) {
            externalJobId = submitVolcSeedance(baseUrl, apiKey, videoModel.getModelCode(), script.videoPrompt(), firstImageDataUri);
            saveExternalJobId(task, externalJobId);
            videoDownloadUrl = pollVolcSeedance(baseUrl, apiKey, externalJobId, progressCallback);
        } else if (providerCode.contains("qwen") || "ALI_WANX".equalsIgnoreCase(videoProvider.getProtocol())) {
            externalJobId = submitAliWanx(apiKey, videoModel.getModelCode(), script.videoPrompt(), firstImageDataUri);
            saveExternalJobId(task, externalJobId);
            videoDownloadUrl = pollAliWanx(apiKey, externalJobId, progressCallback);
        } else {
            externalJobId = submitOpenAiVideoCompat(baseUrl, apiKey, videoModel.getModelCode(), script.videoPrompt(), firstImageDataUri);
            saveExternalJobId(task, externalJobId);
            videoDownloadUrl = pollOpenAiVideoCompat(baseUrl, apiKey, externalJobId, progressCallback);
        }

        // 3. 拉取成片落盘到本地临时存储
        progressCallback.accept("RENDERING", 92);
        String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String relOut = "temp/" + day + "/" + task.getTaskNo() + ".mp4";
        StorageService.StoredFile stored;
        try (InputStream in = URI.create(videoDownloadUrl).toURL().openStream()) {
            stored = storageService.store(relOut, in);
        } catch (Exception e) {
            throw new BusinessException("拉取 AI 视频成片失败：" + e.getMessage());
        }

        int videoLatency = (int) (System.currentTimeMillis() - videoStart);
        BigDecimal durationSec = new BigDecimal("5.00");
        UsageLedger vidLedger = billingService.recordVideoApiUsage(
                task.getId(), task.getUserId(), videoProvider, videoModel, durationSec, videoLatency);
        totalCost = totalCost.add(vidLedger.getCostCny());
        totalBilled = totalBilled.add(vidLedger.getBilledCny());

        return new FfmpegMashupEngine.EngineOutput(
                stored, durationSec, script.douyinTitle(), script.fullSpokenText(), script.hashtags(),
                promptTokens, compTokens, totalCost, totalBilled
        );
    }

    private void saveExternalJobId(VideoTask task, String jobId) {
        task.setExternalJobId(jobId);
        taskMapper.updateById(task);
    }

    // ---------- 1. 火山方舟 豆包 Seedance ----------
    private String submitVolcSeedance(String baseUrl, String apiKey, String modelCode, String prompt, String imageDataUri) {
        List<Map<String, Object>> content = new ArrayList<>();
        content.add(Map.of("type", "text", "text", prompt + " --ratio 9:16 --dur 5"));
        if (imageDataUri != null) {
            content.add(Map.of("type", "image_url", "image_url", Map.of("url", imageDataUri)));
        }
        String raw = restClient.post()
                .uri(baseUrl + "/contents/generations/tasks")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("model", modelCode, "content", content))
                .retrieve().body(String.class);
        try {
            return objectMapper.readTree(raw).path("id").asText();
        } catch (Exception e) {
            throw new BusinessException("提交火山 Seedance 任务失败：" + e.getMessage());
        }
    }

    private String pollVolcSeedance(String baseUrl, String apiKey, String jobId, BiConsumer<String, Integer> cb) {
        for (int i = 0; i < 120; i++) {
            sleepSilently(5000);
            cb.accept("RENDERING", Math.min(88, 40 + i * 2));
            String raw = restClient.get()
                    .uri(baseUrl + "/contents/generations/tasks/" + jobId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .retrieve().body(String.class);
            try {
                JsonNode root = objectMapper.readTree(raw);
                String status = root.path("status").asText("");
                if ("succeeded".equalsIgnoreCase(status)) {
                    return root.path("content").path("video_url").asText();
                }
                if ("failed".equalsIgnoreCase(status) || "canceled".equalsIgnoreCase(status)) {
                    throw new BusinessException("火山视频生成失败：" + root.path("error").path("message").asText("unknown"));
                }
            } catch (BusinessException be) {
                throw be;
            } catch (Exception e) {
                log.warn("Poll Seedance parse warning: {}", e.getMessage());
            }
        }
        throw new BusinessException("视频大模型生成超时（超过 10 分钟）");
    }

    // ---------- 2. 阿里云百炼 通义万相 Wanx ----------
    private String submitAliWanx(String apiKey, String modelCode, String prompt, String imageDataUri) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prompt", prompt);
        if (imageDataUri != null) input.put("img_url", imageDataUri);
        Map<String, Object> body = Map.of(
                "model", modelCode,
                "input", input,
                "parameters", Map.of("resolution", "720P", "prompt_extend", true)
        );
        String raw = restClient.post()
                .uri("https://dashscope.aliyuncs.com/api/v1/services/aigc/video-generation/video-synthesis")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .header("X-DashScope-Async", "enable")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().body(String.class);
        try {
            return objectMapper.readTree(raw).path("output").path("task_id").asText();
        } catch (Exception e) {
            throw new BusinessException("提交通义万相视频任务失败：" + e.getMessage());
        }
    }

    private String pollAliWanx(String apiKey, String jobId, BiConsumer<String, Integer> cb) {
        for (int i = 0; i < 120; i++) {
            sleepSilently(5000);
            cb.accept("RENDERING", Math.min(88, 40 + i * 2));
            String raw = restClient.get()
                    .uri("https://dashscope.aliyuncs.com/api/v1/tasks/" + jobId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .retrieve().body(String.class);
            try {
                JsonNode out = objectMapper.readTree(raw).path("output");
                String st = out.path("task_status").asText("");
                if ("SUCCEEDED".equalsIgnoreCase(st)) {
                    return out.path("video_url").asText();
                }
                if ("FAILED".equalsIgnoreCase(st)) {
                    throw new BusinessException("通义万相生成失败：" + out.path("message").asText("unknown"));
                }
            } catch (BusinessException be) {
                throw be;
            } catch (Exception ignored) {}
        }
        throw new BusinessException("通义万相视频生成超时");
    }

    // ---------- 3. OpenAI Sora / Sub2API 兼容视频端点 ----------
    private String submitOpenAiVideoCompat(String baseUrl, String apiKey, String modelCode, String prompt, String imageDataUri) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelCode);
        body.put("prompt", prompt);
        body.put("size", "720x1280");
        body.put("duration", 5);
        if (imageDataUri != null) body.put("image", imageDataUri);

        String raw = restClient.post()
                .uri(baseUrl + "/videos/generations")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().body(String.class);
        try {
            JsonNode root = objectMapper.readTree(raw);
            if (root.has("id")) return root.path("id").asText();
            if (root.path("data").isArray() && !root.path("data").isEmpty() && root.path("data").get(0).has("url")) {
                return "DIRECT:" + root.path("data").get(0).path("url").asText();
            }
            throw new BusinessException("视频接口未返回任务 ID 或直链");
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException("提交兼容视频 API 失败：" + e.getMessage());
        }
    }

    private String pollOpenAiVideoCompat(String baseUrl, String apiKey, String jobId, BiConsumer<String, Integer> cb) {
        if (jobId.startsWith("DIRECT:")) {
            return jobId.substring(7);
        }
        for (int i = 0; i < 120; i++) {
            sleepSilently(5000);
            cb.accept("RENDERING", Math.min(88, 40 + i * 2));
            String raw = restClient.get()
                    .uri(baseUrl + "/videos/generations/" + jobId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .retrieve().body(String.class);
            try {
                JsonNode root = objectMapper.readTree(raw);
                String st = root.path("status").asText("");
                if ("completed".equalsIgnoreCase(st) || "succeeded".equalsIgnoreCase(st)) {
                    String url = root.path("url").asText("");
                    if (url.isBlank()) url = root.path("data").path(0).path("url").asText("");
                    return url;
                }
                if ("failed".equalsIgnoreCase(st)) {
                    throw new BusinessException("视频生成失败：" + root.path("error").asText("unknown"));
                }
            } catch (BusinessException be) {
                throw be;
            } catch (Exception ignored) {}
        }
        throw new BusinessException("视频 API 轮询超时");
    }

    private void sleepSilently(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
