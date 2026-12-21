package com.aic4j;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.model.BailianAdapter;
import com.aic4j.model.DeepSeekAdapter;
import com.aic4j.model.GlmAdapter;
import com.aic4j.model.ModelAdapter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 使用本地 HTTP 服务验证三个模型适配器的协议和错误处理。 */
class ModelAdapterTest {
    private HttpServer server;
    private String url;
    private String authorization;
    private JsonNode received;
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/chat",
                new HttpHandler() {
                    public void handle(HttpExchange exchange) throws IOException {
                        authorization = exchange.getRequestHeaders().getFirst("Authorization");
                        received = json.readTree(exchange.getRequestBody());
                        byte[] response =
                                "{\"choices\":[{\"message\":{\"content\":\"test reply\"}}]}"
                                        .getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(200, response.length);
                        exchange.getResponseBody().write(response);
                        exchange.close();
                    }
                });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/chat";
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void adaptersSendBearerAndChatMessages() {
        ModelAdapter[] adapters = {
            new DeepSeekAdapter(url, "test-key", json),
            new GlmAdapter(url, "test-key", json),
            new BailianAdapter(url, "test-key", json)
        };
        for (ModelAdapter adapter : adapters) {
            assertEquals("test reply", adapter.chat("test-model", "system text", "user text"));
            assertEquals("Bearer test-key", authorization);
            assertEquals("test-model", received.path("model").asText());
            assertEquals("system", received.path("messages").path(0).path("role").asText());
            assertEquals("user text", received.path("messages").path(1).path("content").asText());
            assertEquals(2048, received.path("max_tokens").asInt());
            if ("DEEPSEEK".equals(adapter.code()))
                assertEquals("disabled", received.path("thinking").path("type").asText());
        }
    }

    @Test
    void adapterPreservesNativeHistoryRoles() {
        ModelAdapter adapter = new DeepSeekAdapter(url, "test-key", json);
        assertEquals("test reply", adapter.chatMessagesWithKey("test-model", "system text",
                java.util.List.of(
                        java.util.Map.of("role", "user", "content", "first question"),
                        java.util.Map.of("role", "assistant", "content", "first reply"),
                        java.util.Map.of("role", "user", "content", "follow up")), null, 64));
        assertEquals(4, received.path("messages").size());
        assertEquals("assistant", received.path("messages").path(2).path("role").asText());
        assertEquals("follow up", received.path("messages").path(3).path("content").asText());
    }

    @Test
    void missingKeyFailsExplicitly() {
        ModelAdapter adapter = new DeepSeekAdapter(url, "", json);
        assertFalse(adapter.configured());
        assertThrows(
                IllegalStateException.class,
                new org.junit.jupiter.api.function.Executable() {
                    public void execute() {
                        adapter.chat("model", "system", "hello");
                    }
                });
    }
}
