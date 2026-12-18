package com.villaai.provider;

public record LlmResponse(
        String content,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        int latencyMs,
        boolean estimatedUsage
) {}
