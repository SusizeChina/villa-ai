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
 * LLM 生成建筑方案图纸提示词与抖音文案 → 异步提交视频大模型 API（支持火山豆包 Seedance、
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
    private final FfmpegMashupEngine compositor;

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
        if (videoModel == null || !Integer.valueOf(1).equals(videoModel.getEnabled())) throw new BusinessException("该 AI 图生视频模板未绑定视频生成模型");
        AiProvider videoProvider = providerMapper.selectById(videoModel.getProviderId());
        if (videoProvider == null || !Integer.valueOf(1).equals(videoProvider.getEnabled()) || videoProvider.getApiKeyEncrypted() == null || videoProvider.getApiKeyEncrypted().isBlank()) {
            throw new BusinessException("视频模型所属厂商 [" + (videoProvider != null ? videoProvider.getDisplayName() : "") + "] 尚未配置 API Key");
        }

        RenderProfile quality = RenderProfile.parse(task.getComplexity());
        BigDecimal clipSeconds = BigDecimal.valueOf(5);
        BigDecimal price = com.villaai.billing.CostCalculator.calculateVideoApiCost(videoModel, clipSeconds).billedCny();
        if (variables.containsKey("_videoQuote") && price.multiply(BigDecimal.valueOf(quality.shots))
                .compareTo(new BigDecimal(variables.get("_videoQuote"))) != 0) {
            throw new BusinessException("视频模型价格已变动，请重新提交");
        }
        if (llmModel == null || !"TEXT_LLM".equals(llmModel.getCapability()) || !"VIDEO_GEN".equals(videoModel.getCapability()))
            throw new BusinessException("所选模型能力不匹配");
        AiProvider llmProvider = providerMapper.selectById(llmModel.getProviderId());
        if (llmProvider == null) throw new BusinessException("文案厂商不可用");
        progressCallback.accept("SCRIPT_GEN", 18);
        String rendered = ArchitecturalStyle.script(PromptTemplateService.renderPrompt(tpl.getSystemPrompt(), variables));
        LlmResponse llmResp = llmGateway.chat(llmProvider, llmModel, rendered,
                ArchitecturalStyle.storyboard(quality.shots) + " 本批第" + task.getBatchIndex() + "条，请变换切入角度。");
        UsageLedger llmLedger = billingService.recordLlmUsage(task.getId(),task.getUserId(),llmProvider,llmModel,"PROMPT_REFINE",llmResp);
        var script = ScriptJsonParser.parse(objectMapper, llmResp.content(), variables);
        if (script.segments().size() != quality.shots || script.segments().stream().anyMatch(part ->
                part.text().length() > 26 || !part.text().matches(".*[一-龥].*"))) {
            throw new BusinessException("文案模型返回的分段或字数不符合配音要求，未调用视频模型");
        }
        BigDecimal totalCost = llmLedger.getCostCny(), totalBilled = llmLedger.getBilledCny();

        String apiKey = crypto.decrypt(videoProvider.getApiKeyEncrypted());
        Path work = null;
        try {
            work = storageService.createWorkDir(task.getTaskNo());
            Map<Long,String> references = new HashMap<>();
            for (int i=0; i<quality.shots; i++) {
                String reference = null;
                if (!assets.isEmpty()) {
                    MediaAsset asset = assets.get(i % assets.size());
                    if (!references.containsKey(asset.getId())) references.put(asset.getId(), compositor.referenceImage(asset,work));
                    reference = references.get(asset.getId());
                }
                final int index = i;
                BiConsumer<String,Integer> progress = (st,n) -> progressCallback.accept(st, 26+(index*60+n*60/100)/quality.shots);
                progress.accept("RENDERING",0);
                String visual = ArchitecturalStyle.nativePrompt(tpl.getName()+"。"+script.videoPrompt(), i, script.segments().get(i).text());
                long start = System.currentTimeMillis();
                String url = generateClip(task,videoProvider,videoModel,apiKey,visual,reference,progress,quality);
                UsageLedger ledger = billingService.recordVideoApiUsage(task.getId(), task.getUserId(),videoProvider,
                        videoModel,clipSeconds,(int)(System.currentTimeMillis()-start));
                totalCost = totalCost.add(ledger.getCostCny());
                totalBilled = totalBilled.add(ledger.getBilledCny());
                URI download = URI.create(url);
                if (!Set.of("https", "http").contains(download.getScheme())) throw new BusinessException("视频下载地址无效");
                var conn = download.toURL().openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(90000);
                try (InputStream in = conn.getInputStream()) {
                    Files.copy(in, work.resolve("input-"+i+".mp4"));
                }
            }
            progressCallback.accept("VOICE_GEN", 90);
            Path result = work.resolve("narrated.mp4");
            var track = compositor.assembleAiSheets(work,script.segments(),quality,tpl.getTtsVoiceCode(),result);
            String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            var stored = storageService.storeFile("temp/"+day+"/"+task.getTaskNo()+".mp4",result);
            return new FfmpegMashupEngine.EngineOutput(stored,track.seconds(),script.douyinTitle(),script.fullSpokenText(),
                    script.hashtags(),llmResp.promptTokens(),llmResp.completionTokens(),totalCost,totalBilled);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("AI 图纸、字幕或配音生成失败，请检查模型和服务器配置");
        } finally {
            storageService.deleteWorkDir(work);
        }
    }

    private String generateClip(VideoTask task, AiProvider videoProvider, AiModel videoModel, String apiKey,
                                String visualPrompt, String firstImageDataUri, BiConsumer<String,Integer> progressCallback,
                                RenderProfile quality) {
        String baseUrl = videoProvider.getBaseUrl().replaceAll("/+$", "");
        String providerCode = videoProvider.getProviderCode().toLowerCase();
        String externalJobId;
        String videoDownloadUrl;
        if (providerCode.contains("doubao") || "VOLC_SEEDANCE".equalsIgnoreCase(videoProvider.getProtocol())) {
            externalJobId = submitVolcSeedance(baseUrl, apiKey, videoModel.getModelCode(), visualPrompt, firstImageDataUri, quality);
            saveExternalJobId(task, externalJobId);
            videoDownloadUrl = pollVolcSeedance(baseUrl, apiKey, externalJobId, progressCallback);
        } else if (providerCode.contains("qwen") || "ALI_WANX".equalsIgnoreCase(videoProvider.getProtocol())) {
            externalJobId = submitAliWanx(apiKey, videoModel.getModelCode(), visualPrompt, firstImageDataUri, quality);
            saveExternalJobId(task, externalJobId);
            videoDownloadUrl = pollAliWanx(apiKey, externalJobId, progressCallback);
        } else {
            externalJobId = submitOpenAiVideoCompat(baseUrl, apiKey, videoModel.getModelCode(), visualPrompt, firstImageDataUri, quality);
            saveExternalJobId(task, externalJobId);
            videoDownloadUrl = pollOpenAiVideoCompat(baseUrl, apiKey, externalJobId, progressCallback);
        }

        return videoDownloadUrl;
    }

    private void saveExternalJobId(VideoTask task, String jobId) {
        if (!jobId.startsWith("DIRECT:")) {
            var update = new VideoTask();
            update.setId(task.getId());
            update.setExternalJobId(jobId);
            taskMapper.updateById(update);
        }
    }

    // ---------- 1. 火山方舟 豆包 Seedance ----------
    private String submitVolcSeedance(String baseUrl, String apiKey, String modelCode, String prompt, String imageDataUri, RenderProfile quality) {
        List<Map<String, Object>> content = new ArrayList<>();
        content.add(Map.of("type", "text", "text", prompt + " --ratio 9:16 --dur 5 --resolution " + quality.width + "p"));
        if (imageDataUri != null) {
            content.add(Map.of("type", "image_url", "image_url", Map.of("url", imageDataUri)));
        }
        Map<String,Object> body = new LinkedHashMap<>(Map.of("model", modelCode, "content", content));
        if (modelCode.contains("seedance-1-5") || modelCode.contains("seedance-2")) body.put("generate_audio", true);
        String raw = restClient.post()
                .uri(baseUrl + "/contents/generations/tasks")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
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
    private String submitAliWanx(String apiKey, String modelCode, String prompt, String imageDataUri, RenderProfile quality) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prompt", prompt);
        if (imageDataUri != null) input.put("img_url", imageDataUri);
        Map<String, Object> body = Map.of(
                "model", modelCode,
                "input", input,
                "parameters", Map.of("resolution", quality.width + "P", "duration", 5, "prompt_extend", false)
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
    private String submitOpenAiVideoCompat(String baseUrl, String apiKey, String modelCode, String prompt, String imageDataUri, RenderProfile quality) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelCode);
        body.put("prompt", prompt);
        body.put("size", quality.width + "x" + quality.height);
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
