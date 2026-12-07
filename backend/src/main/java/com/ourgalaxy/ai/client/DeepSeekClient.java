package com.ourgalaxy.ai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourgalaxy.ai.AiProperties;
import com.ourgalaxy.common.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class DeepSeekClient implements CompanionModelClient {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekClient.class);

    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public DeepSeekClient(AiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    @Override
    public ModelCompletion complete(List<LlmMessage> messages) {
        if (!properties.configured()) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务尚未配置，请先设置服务端模型密钥");
        }

        String payload;
        try {
            payload = objectMapper.writeValueAsString(requestBody(messages));
        } catch (IOException exception) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "AI 请求构造失败");
        }

        HttpRequest request = HttpRequest.newBuilder(endpoint())
                .timeout(properties.readTimeout())
                .header("Authorization", "Bearer " + properties.apiKey())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        for (int attempt = 1; attempt <= 2; attempt++) {
            HttpResponse<String> response = send(request);
            ensureSuccessful(response);
            JsonNode body = readBody(response);
            String content = body.path("choices").path(0).path("message").path("content").asText("");
            if (!content.isBlank()) {
                return new ModelCompletion(
                        content,
                        body.path("usage").path("total_tokens").asInt(0),
                        body.path("choices").path(0).path("finish_reason").asText("")
                );
            }
        }

        throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 没有返回有效内容，请稍后重试");
    }

    private Map<String, Object> requestBody(List<LlmMessage> messages) {
        List<Map<String, String>> payloadMessages = messages.stream()
                .map(message -> Map.of("role", message.role(), "content", message.content()))
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.model());
        body.put("messages", payloadMessages);
        body.put("thinking", Map.of("type", "disabled"));
        body.put("response_format", Map.of("type", "json_object"));
        body.put("max_tokens", properties.maxOutputTokens());
        body.put("stream", false);
        return body;
    }

    private URI endpoint() {
        String baseUrl = properties.resolvedBaseUrl();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        if (baseUrl.endsWith("/chat/completions")) {
            return URI.create(baseUrl);
        }
        return URI.create(baseUrl + "/chat/completions");
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 请求已中断，请稍后重试");
        } catch (IOException exception) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "暂时无法连接 AI 服务，请稍后重试");
        }
    }

    private void ensureSuccessful(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return;
        }
        log.warn("DeepSeek request failed with HTTP status {}", status);
        if (status == 401 || status == 403) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 服务认证失败，请检查服务端配置");
        }
        if (status == 429) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务繁忙，请稍后重试");
        }
        if (status >= 500) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 服务暂时不可用，请稍后重试");
        }
        throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 服务拒绝了本次请求，请缩短消息后重试");
    }

    private JsonNode readBody(HttpResponse<String> response) {
        try {
            JsonNode body = objectMapper.readTree(response.body());
            String finishReason = body.path("choices").path(0).path("finish_reason").asText("");
            if ("length".equals(finishReason)) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 回复被截断，请缩短消息后重试");
            }
            if ("content_filter".equals(finishReason)) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 暂时无法回复这条消息");
            }
            return body;
        } catch (IOException exception) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 服务返回了无法解析的内容");
        }
    }
}
