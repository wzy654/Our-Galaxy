package com.ourgalaxy.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties(prefix = "app.ai")
public record AiProperties(
        String apiKey,
        String baseUrl,
        String model,
        Duration connectTimeout,
        Duration readTimeout,
        int maxContextMessages,
        int maxContextChars,
        int maxProfileChars,
        int maxMessageChars,
        int maxMemoryEntries,
        int maxOutputTokens,
        int maxSharedMemories
) {
    private static final String DEFAULT_BASE_URL = "https://api.deepseek.com";

    public AiProperties {
        if (connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()) {
            connectTimeout = Duration.ofSeconds(10);
        }
        if (readTimeout == null || readTimeout.isNegative() || readTimeout.isZero()) {
            readTimeout = Duration.ofSeconds(60);
        }
        if (maxContextMessages <= 0) maxContextMessages = 12;
        if (maxContextChars <= 0) maxContextChars = 45_000;
        if (maxProfileChars <= 0) maxProfileChars = 20_000;
        if (maxMessageChars <= 0) maxMessageChars = 4_000;
        if (maxMemoryEntries <= 0) maxMemoryEntries = 30;
        if (maxOutputTokens <= 0) maxOutputTokens = 2_048;
        if (maxSharedMemories <= 0) maxSharedMemories = 30;
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank()
                && model != null && !model.isBlank()
                && resolvedBaseUrl() != null;
    }

    public String resolvedBaseUrl() {
        String candidate = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim();
        try {
            URI uri = URI.create(candidate);
            String scheme = uri.getScheme();
            return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    && uri.getHost() != null ? candidate : DEFAULT_BASE_URL;
        } catch (IllegalArgumentException exception) {
            return DEFAULT_BASE_URL;
        }
    }
}
