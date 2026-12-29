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

    /**
     * 执行Server处理并返回相应结果。
     * @throws IOException 文件或流读写失败时抛出。
     */
    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/chat",
                new HttpHandler()
                {
                    /**
                     * 执行当前对象操作处理并返回相应结果。
                     * @param exchange 本次处理使用的exchange对象。
                     * @throws IOException 文件或流读写失败时抛出。
                     */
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

    /**
     * 删除或清理Server。
     */
    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    /**
     * 验证对话适配器发送 Bearer 凭据及聊天消息。
     */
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

    /**
     * 验证模型适配器保留多轮消息中的原始角色顺序。
     */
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

    /**
     * 验证规划调用使用较低随机度，普通工具调用参数保持独立。
     */
    @Test
    void routePlanningUsesLowRandomnessWithoutChangingRegularTools() {
        ModelAdapter adapter = new DeepSeekAdapter(url, "test-key", json);
        java.util.List<java.util.Map<String, Object>> messages = java.util.List.of(java.util.Map.of("role", "user", "content", "test"));
        java.util.List<java.util.Map<String, Object>> tools = java.util.List.of(java.util.Map.of("type", "function"));
        adapter.toolStepWithKey("test-model", messages, tools, null, 64);
        assertFalse(received.has("temperature"));
        adapter.toolPlanWithKey("test-model", messages, tools, null, 64);
        assertEquals(0, received.path("temperature").asInt(-1));
    }

    /**
     * 验证缺少模型密钥时明确返回配置错误。
     */
    @Test
    void missingKeyFailsExplicitly() {
        ModelAdapter adapter = new DeepSeekAdapter(url, "", json);
        assertFalse(adapter.configured());
        assertThrows(
                IllegalStateException.class,
                new org.junit.jupiter.api.function.Executable()
                {
                    /**
                     * 执行当前操作并返回处理结果。
                     */
                    public void execute() {
                        adapter.chat("model", "system", "hello");
                    }
                });
    }
}
