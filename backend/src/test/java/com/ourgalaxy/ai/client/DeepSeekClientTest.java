package com.ourgalaxy.ai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourgalaxy.ai.AiProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeepSeekClientTest {

    @Test
    void shouldSendJsonModeRequestAndRetryBlankContent() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet();
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String response = calls.get() == 1
                    ? "{\"choices\":[{\"message\":{\"content\":\"   \"},\"finish_reason\":\"stop\"}],\"usage\":{\"total_tokens\":0}}"
                    : "{\"choices\":[{\"message\":{\"content\":\"{\\\"reply\\\":\\\"我在。\\\",\\\"memory\\\":{\\\"shouldSave\\\":false,\\\"entry\\\":\\\"\\\"}}\"},\"finish_reason\":\"stop\"}],\"usage\":{\"total_tokens\":18}}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();

        try {
            AiProperties properties = new AiProperties(
                    "unit-test-key",
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "deepseek-flash",
                    null,
                    null,
                    0, 0, 0, 0, 0, 0, 0
            );
            DeepSeekClient client = new DeepSeekClient(properties, new ObjectMapper());
            ModelCompletion completion = client.complete(List.of(new LlmMessage("user", "你好")));

            assertEquals(2, calls.get());
            assertEquals(18, completion.totalTokens());
            assertTrue(completion.content().contains("我在"));
            assertEquals("Bearer unit-test-key", authorization.get());

            JsonNode body = new ObjectMapper().readTree(requestBody.get());
            assertEquals("deepseek-flash", body.path("model").asText());
            assertEquals("disabled", body.path("thinking").path("type").asText());
            assertEquals("json_object", body.path("response_format").path("type").asText());
            assertEquals(false, body.path("stream").asBoolean());
        } finally {
            server.stop(0);
        }
    }
}
