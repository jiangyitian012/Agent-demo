package com.aic4j.service.impl.tool;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.AgentPlugin;
import com.aic4j.security.SecretCipher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 覆盖本机 MCP 服务和普通 JSON 工具的真实网络通信。测试进程只批准临时监听的端口。
 * 不使用第三方密钥、不执行真实外部动作。
 */
class ToolTransportProtocolTest {
    private static final String HELLO = """
            {"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","capabilities":{"tools":{}}}}
            """.trim();
    private static final String LIST = """
            {"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"clock","inputSchema":{"type":"object"}}]}}
            """.trim();
    private final ObjectMapper json = new ObjectMapper();
    private final MockWebServer server = new MockWebServer();
    private final SafeRemoteClient remote = new SafeRemoteClient(json);
    private final SecretCipher cipher = mock(SecretCipher.class);
    private final PluginTransport transport = new PluginTransport(remote, cipher, json);
    private final AgentPlugin plugin = new AgentPlugin();

    /** 只信任本次测试服务的准确主机和端口。 */
    @BeforeEach void setup() throws Exception {
        server.start();
        plugin.serverId = 9L;
        plugin.protocol = "MCP_HTTP";
        plugin.endpointUrl = server.url("/mcp").toString();
        plugin.remoteName = "clock";
        ReflectionTestUtils.setField(remote, "trustedPluginHosts", server.getHostName() + ":" + server.getPort());
    }

    /** 关闭本用例的模拟服务。 */
    @AfterEach void stop() throws Exception { server.shutdown(); }

    /** 固定 JSON 响应便于组合握手、通知和多个分页结果。 */
    private MockResponse jsonResponse(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    /** 读取单条本机报文，缺少预期请求时快速失败。 */
    private RecordedRequest next() throws Exception {
        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        return request;
    }

    /** 服务端使用事件流回包，客户端需忽略通知，带上协商版本、会话及下一页游标。 */
    @Test void streamableDiscoveryFollowsCursorButDoesNotRunAnything() throws Exception {
        server.enqueue(jsonResponse(HELLO).setHeader("Mcp-Session-Id", "fixture-session"));
        server.enqueue(new MockResponse().setResponseCode(202));
        String page = LIST.substring(0, LIST.length() - 2) + ",\"nextCursor\":\"second\"}}";
        server.enqueue(new MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n\ndata: " + page + "\n\n"));
        server.enqueue(jsonResponse(LIST.replace("\"id\":2", "\"id\":3").replace("clock", "weather")));
        server.enqueue(new MockResponse().setResponseCode(204));
        ArrayNode tools = transport.discover(plugin);
        assertEquals(2, tools.size());
        assertEquals("weather", tools.get(1).path("name").asText());
        List<String> methods = new ArrayList<String>();
        for (int i = 0; i < 4; i++) {
            RecordedRequest request = next();
            JsonNode data = json.readTree(request.getBody().readUtf8());
            methods.add(data.path("method").asText());
            if (i > 0) {
                assertEquals("fixture-session", request.getHeader("Mcp-Session-Id"));
                assertEquals("2025-06-18", request.getHeader("MCP-Protocol-Version"));
            }
            if (i == 3) assertEquals("second", data.at("/params/cursor").asText());
        }
        assertEquals(List.of("initialize", "notifications/initialized", "tools/list", "tools/list"), methods);
        assertEquals("DELETE", next().getMethod());
        assertEquals(5, server.getRequestCount());
    }

    /** 执行只发送一次且带稳定幂等编号，自定义密钥头不能出现在请求正文中。 */
    @Test void callUsesFinalArgumentsAndOperationId() throws Exception {
        plugin.authHeader = "X-API-Key";
        plugin.authCipher = "encrypted-fixture";
        when(cipher.decrypt(plugin.authCipher)).thenReturn("header-only-fixture");
        server.enqueue(jsonResponse(HELLO));
        server.enqueue(new MockResponse().setResponseCode(202));
        server.enqueue(jsonResponse("""
                {"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"ok"}]}}
                """));
        String response = transport.invoke(plugin, json.createObjectNode().put("zone","UTC"), "op-17");
        assertEquals("ok", json.readTree(response).at("/content/0/text").asText());
        assertNull(next().getHeader("Idempotency-Key"));
        assertNull(next().getHeader("Idempotency-Key"));
        RecordedRequest action = next();
        assertEquals("op-17", action.getHeader("Idempotency-Key"));
        assertEquals("header-only-fixture", action.getHeader("X-API-Key"));
        assertNull(action.getHeader("Authorization"));
        JsonNode data = json.readTree(action.getBody().readUtf8());
        assertFalse(data.toString().contains("header-only-fixture"));
        assertEquals("tools/call", data.path("method").asText());
        assertEquals("clock", data.at("/params/name").asText());
        assertEquals("UTC", data.at("/params/arguments/zone").asText());
        assertEquals(3, server.getRequestCount());
    }

    /** 旧版 SSE 通过下行流返回握手和目录，只允许向同源连接发送请求。 */
    @Test void legacyEventStreamUsesSameOriginOnly() throws Exception {
        plugin.protocol = "MCP_SSE";
        String hello = HELLO.replace("2025-06-18", "2024-11-05");
        server.enqueue(new MockResponse().setHeader("Content-Type","text/event-stream")
                .setBody("event: endpoint\ndata: /rpc?sessionId=test\n\n: ping\n\ndata: " + hello + "\n\ndata: " + LIST + "\n\n"));
        for (int i = 0; i < 3; i++) server.enqueue(new MockResponse().setResponseCode(202));
        assertEquals(1, transport.discover(plugin).size());
        assertEquals("GET", next().getMethod());
        for (int i = 0; i < 3; i++) assertEquals("/rpc?sessionId=test", next().getPath());
        server.enqueue(new MockResponse().setHeader("Content-Type","text/event-stream")
                .setBody("event: endpoint\ndata: https://other.invalid/rpc\n\n"));
        assertThrows(IllegalStateException.class, new Executable() {
            public void execute() throws Exception { transport.discover(plugin); }
        });
        assertEquals(5, server.getRequestCount());
    }

    /** WebSocket 扩展走同一 JSON-RPC 生命周期，不把通知当作目录。 */
    @Test void websocketLifecycle() throws Exception {
        plugin.protocol = "MCP_WS";
        plugin.endpointUrl = plugin.endpointUrl.replace("http:", "ws:");
        server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
            @Override public void onMessage(WebSocket socket, String text) {
                if (text.contains("\"initialize\"")) socket.send(HELLO);
                if (text.contains("tools/list")) socket.send(LIST);
            }
        }));
        assertEquals("clock", transport.discover(plugin).at("/0/name").asText());
        assertEquals("websocket", next().getHeader("Upgrade"));
    }

    /** 私网未放行、伪造认证头、目录引用外部地址和 HTTP 重定向均不能越过边界。 */
    @Test void invalidSchemaHostAndRedirectAreRejected() throws Exception {
        assertFalse(ToolConnection.validHeader("X-Forwarded-For"));
        assertFalse(ToolConnection.validHeader("Cookie"));
        ObjectNode input = json.createObjectNode().put("type", "object");
        input.putObject("properties").putObject("x").put("$ref", "https://other.invalid/schema");
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { ToolDefinitions.schema(input); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() throws Exception { new PluginTransport(new SafeRemoteClient(json), cipher, json).discover(plugin); }
        });
        assertEquals(0, server.getRequestCount());
        plugin.protocol = "HTTP_JSON";
        server.enqueue(new MockResponse().setResponseCode(307).setHeader("Location", "/redirected"));
        assertThrows(IllegalStateException.class, new Executable() {
            public void execute() throws Exception { transport.invoke(plugin, json.createObjectNode(), "op-18"); }
        });
        assertEquals(1, server.getRequestCount());
    }

    /** 远端不能强制开启工具，已审核的参数定义变化时必须重新选择。 */
    @Test void discoveredSchemaNeedsReviewAndChangedSchemaDoesNotInheritSelection() throws Exception {
        ObjectNode raw = (ObjectNode) json.readTree(LIST).at("/result/tools/0");
        raw.put("enabled", true);
        ObjectNode local = ToolDefinitions.definition(raw, null);
        assertFalse(local.path("enabled").asBoolean());
        ArrayNode old = json.createArrayNode().add(local.put("enabled", true));
        assertTrue(ToolDefinitions.definition(raw, old).path("enabled").asBoolean());
        raw.put("description", "新的说明");
        assertFalse(ToolDefinitions.definition(raw, old).path("enabled").asBoolean());
    }

    /** 内置方言可以复用同一份本地类型，未知方言和自引用不能进入保存或执行阶段。 */
    @Test void onlyFiniteLocalDefinitionsCanValidateParameters() {
        ObjectNode input = json.createObjectNode().put("type", "object")
                .put("$schema", "https://json-schema.org/draft/2020-12/schema");
        ObjectNode local = input.putObject("$defs").putObject("filter").put("type", "integer");
        input.putObject("properties").putObject("id").put("$ref", "#/$defs/filter");
        ToolDefinitions.schema(input);
        assertTrue(ToolDefinitions.accepts(input, json.createObjectNode().put("id", 7)));
        assertFalse(ToolDefinitions.accepts(input, json.createObjectNode().put("id", "7")));
        local.put("$ref", "#/$defs/filter");
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { ToolDefinitions.schema(input); }
        });
        local.remove("$ref");
        local.put("$schema", "https://other.invalid/schema");
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { ToolDefinitions.schema(input); }
        });
        assertFalse(ToolDefinitions.accepts(input, json.createObjectNode()));
    }
}
