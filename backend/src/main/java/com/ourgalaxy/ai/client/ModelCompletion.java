package com.ourgalaxy.ai.client;

public record ModelCompletion(
        String content,
        int totalTokens,
        String finishReason
) {
}
