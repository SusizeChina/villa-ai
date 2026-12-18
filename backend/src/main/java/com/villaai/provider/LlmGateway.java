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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一多厂商大模型调用网关：
 * - OPENAI_COMPAT: 豆包、DeepSeek、通义千问、OpenAI、Sub2API、OneAPI 等全部兼容 OpenAI 接口
 * - ANTHROPIC: Anthropic Claude /v1/messages
 * - GEMINI: Google Gemini generateContent
 * 精准提取各厂商原始 prompt/completion tokens 用于费用精确核算。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmGateway {
    private final RestClient restClient;
    private final AesGcmCrypto crypto;
    private final ObjectMapper objectMapper;

    public LlmResponse chat(AiProvider provider, AiModel model, String systemPrompt, String userMessage) {
        if (provider.getApiKeyEncrypted() == null || provider.getApiKeyEncrypted().isBlank()) {
            throw new BusinessException("厂商 [" + provider.getDisplayName() + "] 尚未配置 API Key，请管理员先前往配置");
        }
        String apiKey = crypto.decrypt(provider.getApiKeyEncrypted());
        String baseUrl = provider.getBaseUrl().replaceAll("/+$", "");
        long start = System.currentTimeMillis();

        return switch (provider.getProtocol().toUpperCase()) {
            case "ANTHROPIC" -> callAnthropic(baseUrl, apiKey, model.getModelCode(), systemPrompt, userMessage, start);
            case "GEMINI" -> callGemini(baseUrl, apiKey, model.getModelCode(), systemPrompt, userMessage, start);
            default -> callOpenAiCompatible(baseUrl, apiKey, model.getModelCode(), systemPrompt, userMessage, start);
        };
    }

    private LlmResponse callOpenAiCompatible(String baseUrl, String apiKey, String modelCode,
                                             String systemPrompt, String userMessage, long start) {
        String url = baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelCode);
        body.put("temperature", 0.85);
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userMessage)
        ));

        String raw = restClient.post()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);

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
            throw new BusinessException("解析大模型响应失败：" + e.getMessage());
        }
    }

    private LlmResponse callAnthropic(String baseUrl, String apiKey, String modelCode,
                                      String systemPrompt, String userMessage, long start) {
        String url = baseUrl.endsWith("/messages") ? baseUrl : baseUrl + "/messages";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelCode);
        body.put("max_tokens", 2048);
        body.put("system", systemPrompt);
        body.put("messages", List.of(Map.of("role", "user", "content", userMessage)));

        String raw = restClient.post()
                .uri(url)
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);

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
            throw new BusinessException("解析 Claude 响应失败：" + e.getMessage());
        }
    }

    private LlmResponse callGemini(String baseUrl, String apiKey, String modelCode,
                                   String systemPrompt, String userMessage, long start) {
        String url = baseUrl + "/models/" + modelCode + ":generateContent?key=" + apiKey;
        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userMessage))))
        );

        String raw = restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);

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
            throw new BusinessException("解析 Gemini 响应失败：" + e.getMessage());
        }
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
