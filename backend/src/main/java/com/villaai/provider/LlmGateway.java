package com.villaai.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.common.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一多厂商大模型调用网关：
 * - OPENAI_COMPAT: 豆包、DeepSeek、通义千问、OpenAI、Sub2API、OneAPI 等全部兼容 OpenAI 接口
 * - ANTHROPIC: Anthropic Claude /v1/messages
 * - GEMINI: Google Gemini generateContent
 * 精准提取各厂商原始 prompt/completion tokens 用于费用精确核算，并记录完整错误日志。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmGateway {
    private final RestClient restClient;
    private final AesGcmCrypto crypto;
    private final ObjectMapper objectMapper;

    public LlmResponse chat(AiProvider provider, AiModel model, String systemPrompt, String userMessage) {
        String apiKey = resolveApiKey(provider);
        return chatWithRawKey(provider, apiKey, model.getModelCode(), systemPrompt, userMessage);
    }

    public LlmResponse chatWithRawKey(AiProvider provider, String apiKey, String modelCode,
                                      String systemPrompt, String userMessage) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException("厂商 [" + provider.getDisplayName() + "] 尚未配置 API Key，请管理员先前往配置");
        }
        String baseUrl = provider.getBaseUrl().replaceAll("/+$", "");
        String protocol = provider.getProtocol() != null ? provider.getProtocol().toUpperCase() : "OPENAI_COMPAT";
        long start = System.currentTimeMillis();

        return switch (protocol) {
            case "ANTHROPIC" -> callAnthropic(provider, baseUrl, apiKey, modelCode, systemPrompt, userMessage, start);
            case "GEMINI" -> callGemini(provider, baseUrl, apiKey, modelCode, systemPrompt, userMessage, start);
            default -> callOpenAiCompatible(provider, baseUrl, apiKey, modelCode, systemPrompt, userMessage, start);
        };
    }

    public String resolveEndpointUrl(AiProvider provider, String modelCode) {
        String baseUrl = provider.getBaseUrl() != null ? provider.getBaseUrl().replaceAll("/+$", "") : "";
        String protocol = provider.getProtocol() != null ? provider.getProtocol().toUpperCase() : "OPENAI_COMPAT";
        return switch (protocol) {
            case "ANTHROPIC" -> baseUrl.endsWith("/messages") ? baseUrl : baseUrl + "/messages";
            case "GEMINI" -> baseUrl + "/models/" + modelCode + ":generateContent";
            default -> baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        };
    }

    /**
     * 向兼容 /models 端点的厂商拉取当前 API Key 实际可用的模型 ID 列表（如 Sub2API / OneAPI / OpenAI / DeepSeek / Qwen）。
     */
    public List<String> listRemoteModels(AiProvider provider, String rawApiKeyOverride) {
        String apiKey = (rawApiKeyOverride != null && !rawApiKeyOverride.isBlank())
                ? rawApiKeyOverride.trim()
                : resolveApiKey(provider);
        String baseUrl = provider.getBaseUrl().replaceAll("/+$", "");
        String protocol = provider.getProtocol() != null ? provider.getProtocol().toUpperCase() : "OPENAI_COMPAT";

        String url;
        RestClient.RequestHeadersSpec<?> req;
        if ("GEMINI".equals(protocol)) {
            url = baseUrl + "/models";
            req = restClient.get().uri(url + "?key=" + apiKey).accept(MediaType.APPLICATION_JSON);
        } else if ("ANTHROPIC".equals(protocol)) {
            url = baseUrl + "/models";
            req = restClient.get().uri(url)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .accept(MediaType.APPLICATION_JSON);
        } else {
            url = baseUrl.endsWith("/chat/completions")
                    ? baseUrl.substring(0, baseUrl.length() - "/chat/completions".length()) + "/models"
                    : baseUrl + "/models";
            req = restClient.get().uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .accept(MediaType.APPLICATION_JSON);
        }

        try {
            String raw = req.retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(raw);
            List<String> ids = new ArrayList<>();
            if (root.has("data") && root.get("data").isArray()) {
                for (JsonNode n : root.get("data")) {
                    String id = n.path("id").asText("");
                    if (!id.isBlank()) ids.add(id);
                }
            } else if (root.has("models") && root.get("models").isArray()) {
                for (JsonNode n : root.get("models")) {
                    String name = n.path("name").asText("");
                    if (name.startsWith("models/")) name = name.substring("models/".length());
                    if (!name.isBlank()) ids.add(name);
                }
            }
            return ids;
        } catch (RestClientResponseException e) {
            log.warn("Remote models probe failed [provider={}, url={}, status={}]: {}",
                    provider.getProviderCode(), url, e.getStatusCode().value(), truncate(e.getResponseBodyAsString(), 300));
            throw toLlmApiException(url, "models", e);
        } catch (Exception e) {
            log.warn("Remote models probe error [provider={}, url={}]: {}",
                    provider.getProviderCode(), url, e.getMessage());
            throw new LlmApiException(0, url, "models", null, "拉取远程模型列表失败：" + e.getMessage(), e);
        }
    }

    private String resolveApiKey(AiProvider provider) {
        if (provider.getApiKeyEncrypted() == null || provider.getApiKeyEncrypted().isBlank()) {
            throw new BusinessException("厂商 [" + provider.getDisplayName() + "] 尚未配置 API Key，请管理员先前往配置");
        }
        return crypto.decrypt(provider.getApiKeyEncrypted());
    }

    private LlmResponse callOpenAiCompatible(AiProvider provider, String baseUrl, String apiKey, String modelCode,
                                             String systemPrompt, String userMessage, long start) {
        String url = baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelCode);
        String lowerModel = modelCode != null ? modelCode.toLowerCase() : "";
        boolean isReasoningModel = lowerModel.startsWith("o1") || lowerModel.startsWith("o3")
                || lowerModel.startsWith("o4") || lowerModel.startsWith("gpt-5");
        if (!isReasoningModel) {
            body.put("temperature", 0.85);
        }
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userMessage)
        ));

        String raw;
        try {
            raw = restClient.post()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            log.error("LLM API HTTP error [provider={}, protocol=OPENAI_COMPAT, url={}, model={}, status={}]: {}",
                    provider.getProviderCode(), url, modelCode, e.getStatusCode().value(), truncate(e.getResponseBodyAsString(), 500));
            throw toLlmApiException(url, modelCode, e);
        } catch (Exception e) {
            log.error("LLM API transport error [provider={}, protocol=OPENAI_COMPAT, url={}, model={}]: {}",
                    provider.getProviderCode(), url, modelCode, e.getMessage(), e);
            throw new LlmApiException(0, url, modelCode, null, "请求接口网络异常（" + url + "）：" + e.getMessage(), e);
        }

        int latency = (int) (System.currentTimeMillis() - start);
        try {
            JsonNode root = objectMapper.readTree(raw);
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            JsonNode usage = root.path("usage");
            int promptTokens = usage.path("prompt_tokens").asInt(0);
            int compTokens = usage.path("completion_tokens").asInt(0);
            int totalTokens = usage.path("total_tokens").asInt(promptTokens + compTokens);
            boolean est = false;
            if (totalTokens == 0) {
                promptTokens = estimateTokens(systemPrompt + userMessage);
                compTokens = estimateTokens(content);
                totalTokens = promptTokens + compTokens;
                est = true;
            }
            return new LlmResponse(content, promptTokens, compTokens, totalTokens, latency, est);
        } catch (Exception e) {
            log.error("Failed to parse OpenAI-compatible response [provider={}, url={}, model={}]: raw={}",
                    provider.getProviderCode(), url, modelCode, truncate(raw, 400), e);
            throw new LlmApiException(200, url, modelCode, truncate(raw, 300), "解析大模型响应失败：" + e.getMessage(), e);
        }
    }

    private LlmResponse callAnthropic(AiProvider provider, String baseUrl, String apiKey, String modelCode,
                                      String systemPrompt, String userMessage, long start) {
        String url = baseUrl.endsWith("/messages") ? baseUrl : baseUrl + "/messages";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelCode);
        body.put("max_tokens", 2048);
        body.put("system", systemPrompt);
        body.put("messages", List.of(Map.of("role", "user", "content", userMessage)));

        String raw;
        try {
            raw = restClient.post()
                    .uri(url)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            log.error("LLM API HTTP error [provider={}, protocol=ANTHROPIC, url={}, model={}, status={}]: {}",
                    provider.getProviderCode(), url, modelCode, e.getStatusCode().value(), truncate(e.getResponseBodyAsString(), 500));
            throw toLlmApiException(url, modelCode, e);
        } catch (Exception e) {
            log.error("LLM API transport error [provider={}, protocol=ANTHROPIC, url={}, model={}]: {}",
                    provider.getProviderCode(), url, modelCode, e.getMessage(), e);
            throw new LlmApiException(0, url, modelCode, null, "请求 Claude 接口网络异常（" + url + "）：" + e.getMessage(), e);
        }

        int latency = (int) (System.currentTimeMillis() - start);
        try {
            JsonNode root = objectMapper.readTree(raw);
            String content = root.path("content").path(0).path("text").asText("");
            JsonNode usage = root.path("usage");
            int inTokens = usage.path("input_tokens").asInt(0);
            int outTokens = usage.path("output_tokens").asInt(0);
            boolean est = (inTokens + outTokens) == 0;
            if (est) {
                inTokens = estimateTokens(systemPrompt + userMessage);
                outTokens = estimateTokens(content);
            }
            return new LlmResponse(content, inTokens, outTokens, inTokens + outTokens, latency, est);
        } catch (Exception e) {
            log.error("Failed to parse Anthropic response [provider={}, url={}, model={}]: raw={}",
                    provider.getProviderCode(), url, modelCode, truncate(raw, 400), e);
            throw new LlmApiException(200, url, modelCode, truncate(raw, 300), "解析 Claude 响应失败：" + e.getMessage(), e);
        }
    }

    private LlmResponse callGemini(AiProvider provider, String baseUrl, String apiKey, String modelCode,
                                   String systemPrompt, String userMessage, long start) {
        String safeUrl = baseUrl + "/models/" + modelCode + ":generateContent";
        String url = safeUrl + "?key=" + apiKey;
        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userMessage))))
        );

        String raw;
        try {
            raw = restClient.post()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            log.error("LLM API HTTP error [provider={}, protocol=GEMINI, url={}, model={}, status={}]: {}",
                    provider.getProviderCode(), safeUrl, modelCode, e.getStatusCode().value(), truncate(e.getResponseBodyAsString(), 500));
            throw toLlmApiException(safeUrl, modelCode, e);
        } catch (Exception e) {
            log.error("LLM API transport error [provider={}, protocol=GEMINI, url={}, model={}]: {}",
                    provider.getProviderCode(), safeUrl, modelCode, e.getMessage(), e);
            throw new LlmApiException(0, safeUrl, modelCode, null, "请求 Gemini 接口网络异常（" + safeUrl + "）：" + e.getMessage(), e);
        }

        int latency = (int) (System.currentTimeMillis() - start);
        try {
            JsonNode root = objectMapper.readTree(raw);
            String content = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            JsonNode meta = root.path("usageMetadata");
            int inTokens = meta.path("promptTokenCount").asInt(0);
            int outTokens = meta.path("candidatesTokenCount").asInt(0);
            int total = meta.path("totalTokenCount").asInt(inTokens + outTokens);
            boolean est = total == 0;
            if (est) {
                inTokens = estimateTokens(systemPrompt + userMessage);
                outTokens = estimateTokens(content);
                total = inTokens + outTokens;
            }
            return new LlmResponse(content, inTokens, outTokens, total, latency, est);
        } catch (Exception e) {
            log.error("Failed to parse Gemini response [provider={}, url={}, model={}]: raw={}",
                    provider.getProviderCode(), safeUrl, modelCode, truncate(raw, 400), e);
            throw new LlmApiException(200, safeUrl, modelCode, truncate(raw, 300), "解析 Gemini 响应失败：" + e.getMessage(), e);
        }
    }

    private LlmApiException toLlmApiException(String targetUrl, String modelCode, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String body = e.getResponseBodyAsString();
        String extracted = extractUpstreamErrorMessage(body);
        String msg = "HTTP " + status + "（模型 " + modelCode + "）：" + (extracted != null ? extracted : truncate(body, 220));
        return new LlmApiException(status, targetUrl, modelCode, truncate(body, 400), msg, e);
    }

    private String extractUpstreamErrorMessage(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.has("error")) {
                JsonNode err = root.get("error");
                if (err.isObject() && err.has("message")) {
                    return err.get("message").asText();
                }
                if (err.isTextual()) {
                    return err.asText();
                }
            }
            if (root.has("message")) {
                return root.get("message").asText();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 127) cjk++; else other++;
        }
        return Math.max(1, (int) Math.ceil(cjk / 1.4 + other / 4.0));
    }
}
