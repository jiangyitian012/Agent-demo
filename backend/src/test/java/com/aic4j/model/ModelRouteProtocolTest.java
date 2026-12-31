package com.aic4j.model;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.ModelRoute;
import com.aic4j.entity.RetrievalModel;
import com.aic4j.security.TenantContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * 在本机临时端口校验真实 HTTP 报文。所有响应均为固定测试样本，不使用业务库或厂商密钥。
 * 两种引擎需要产生相同的函数调用建议，模型适配器本身不得执行该建议。
 */
class ModelRouteProtocolTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ModelRoute route = new ModelRoute();
    private final AtomicInteger count = new AtomicInteger();
    private HttpServer server;
    private volatile JsonNode last;
    private volatile String path;
    private volatile String auth;
    private volatile String tenant;
    private volatile String reply;
    private volatile int status = 200;

    /** 记录请求后按当前用例的固定内容响应，禁止向其他地址发送流量。 */
    @BeforeEach void start() throws Exception {
        TenantContext.set(301L);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new HttpHandler() {
            public void handle(HttpExchange connection) throws IOException {
                try (connection) {
                    count.incrementAndGet();
                    path = connection.getRequestURI().getPath();
                    auth = connection.getRequestHeaders().getFirst("Authorization");
                    tenant = connection.getRequestHeaders().getFirst("tenantId");
                    last = json.readTree(connection.getRequestBody());
                    byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                    connection.getResponseHeaders().set("Content-Type",
                            reply.startsWith("data:") ? "text/event-stream" : "application/json");
                    connection.sendResponseHeaders(status, bytes.length);
                    connection.getResponseBody().write(bytes);
                }
            }
        });
        server.start();
        route.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        route.id = 9L;
        route.enabled = true;
        route.timeoutSeconds = 5;
    }

    /** 每次都结束测试服务器并清理线程身份。 */
    @AfterEach void stop() { server.stop(0); TenantContext.clear(); }

    /** 返回同一厂商的两种具体实现，分别真的走一遍各自的 HTTP 栈。 */
    private List<ModelAdapter> engines() {
        ProviderCatalog.Provider provider = ProviderCatalog.require("OPENAI");
        return List.of(new CompatibleChatAdapter(provider, route, "test-model", json),
                new SpringChatAdapter(provider, route, json));
    }

    /** 逐项检查模型名、认证头、多轮消息和预算，并确保 SDK 不执行工具或重发请求。 */
    @Test void bothEnginesPreserveHistoryAndOnlyProposeTools() {
        for (ModelAdapter adapter : engines()) {
            int before = count.get();
            reply = """
                    {"id":"r1","object":"chat.completion","created":101,"model":"test-model",
                    "choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"收到"}}],
                    "usage":{"prompt_tokens":6,"completion_tokens":2,"total_tokens":8}}
                    """;
            String text = adapter.chatMessagesWithKey("test-model", "规则", List.of(
                    Map.of("role","assistant","content","上一轮"),Map.of("role","user","content","本轮")), "example", 71);
            assertEquals("收到", text);
            assertEquals("/v1/chat/completions", path);
            assertEquals("Bearer example", auth);
            assertEquals("test-model", last.path("model").asText());
            assertEquals("上一轮", last.at("/messages/1/content").asText());
            assertEquals(71, last.path("max_tokens").asInt());
            reply = """
                    {"id":"r2","object":"chat.completion","created":102,"model":"test-model",
                    "choices":[{"index":0,"finish_reason":"tool_calls","message":{"role":"assistant","content":null,
                    "tool_calls":[{"id":"a1","type":"function","function":{"name":"clock","arguments":"{}"}}]}}]}
                    """;
            Map<String, Object> result = adapter.toolPlanWithKey("test-model", List.of(Map.of("role","user","content","时间")),
                    List.of(Map.of("type","function","function",Map.of("name","clock","description","查询时间",
                            "parameters", Map.of("type","object","properties",Map.of())))), "example", 72);
            assertEquals("clock", last.at("/tools/0/function/name").asText());
            assertEquals("object", last.at("/tools/0/function/parameters/type").asText());
            assertEquals("a1", json.valueToTree(result).at("/tool_calls/0/id").asText());
            assertEquals(before + 2, count.get());
        }
    }

    /** 观察传给流式消费者的中文片段，丢失结束帧时禁止当成成功。 */
    @Test void streamHasTerminalFrameAndEmitsOnce() {
        for (ModelAdapter adapter : engines()) {
            reply = """
                    data: {"id":"r1","object":"chat.completion.chunk","created":100,"model":"test-model","choices":[{"index":0,"delta":{"role":"assistant","content":"你好"}}]}

                    data: {"id":"r1","object":"chat.completion.chunk","created":100,"model":"test-model","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

                    data: [DONE]

                    """;
            StringBuilder sent = new StringBuilder();
            try (ModelCallContext context = ModelCallContext.open(new Consumer<String>() {
                public void accept(String value) { sent.append(value); }
            }, null, null, false)) {
                assertEquals("你好", adapter.streamMessagesWithKey("test-model", "规则",
                        List.of(Map.of("role","user","content","您好")), "example", 128));
                assertEquals("你好", sent.toString());
                assertTrue(last.path("stream").asBoolean());
            }
            reply = reply.substring(0, reply.indexOf("\n\n") + 2);
            assertThrows(IllegalStateException.class, new Executable() {
                public void execute() { adapter.streamMessagesWithKey("test-model", "规则",
                        List.of(Map.of("role","user","content","您好")), "example", 128); }
            });
        }
    }

    /** 失败文本中故意放置标记，确保异常不向控制台返回上游正文，且每个引擎只发送一次请求。 */
    @Test void errorDoesNotRetryOrExposePayload() {
        status = 429;
        reply = "{\"error\":{\"message\":\"fixture-secret-exposure\"}}";
        for (ModelAdapter adapter : engines()) {
            int before = count.get();
            RuntimeException error = assertThrows(RuntimeException.class, new Executable() {
                public void execute() { adapter.chatWithKey("test-model","规则","本轮","example", 120); }
            });
            assertFalse(error.getMessage().contains("fixture-secret-exposure"));
            assertEquals(before + 1, count.get());
        }
    }

    /** 网关的租户编号和智能体编号来自本地上下文，未完成的结果不得展示。 */
    @Test void gatewayIdentityAndCompletion() {
        GatewayAdapter adapter = new GatewayAdapter(route, json);
        try (ModelCallContext context = ModelCallContext.open(null, null, null, false)) {
            ModelCallContext.bindAgent(71L);
            reply = "{\"success\":true,\"streamDone\":true,\"output\":{\"text\":\"网关回答\"}}";
            assertEquals("网关回答", adapter.chatWithKey("gateway-model","规则","tenantId=7","example",192));
            assertEquals("301", tenant);
            assertEquals("301", last.path("tenantId").asText());
            assertEquals("71", last.path("agentId").asText());
            assertEquals("chat.generate", last.path("capabilityCode").asText());
            assertEquals("/v1/ai/capabilities/invoke", path);
            assertFalse(last.toString().contains("example"));
            reply = "{\"success\":true,\"streamDone\":false,\"output\":\"尚未结束\"}";
            assertThrows(IllegalStateException.class, new Executable() {
                public void execute() { adapter.chatWithKey("gateway-model","规则","本轮","example", 120); }
            });
        }
    }

    /** 上游限流及服务端故障应该进入保护计数，单个错误请求不能影响其他用户。 */
    @Test void sameOutageClassificationAcrossEngines() {
        reply = "{\"error\":{\"message\":\"do-not-display\"}}";
        for (ModelAdapter adapter : engines()) {
            for (int code : List.of(400, 403, 429, 503)) {
                status = code;
                int before = count.get();
                IllegalStateException failure = assertThrows(IllegalStateException.class, new Executable() {
                    @Override public void execute() { adapter.chatWithKey("test-model", "规则", "本轮", "example", 120); }
                });
                assertEquals(code == 429 || code >= 500, failure instanceof ModelUnavailableException);
                assertFalse(failure.getMessage().contains("do-not-display"));
                assertEquals(before + 1, count.get());
            }
        }
    }

    /** 直连和 Spring AI 都要在 JSON 反序列化之前拦截超大响应，不能以空结果继续图执行。 */
    @Test void oversizedModelRepliesAreRejected() {
        reply = " ".repeat(ModelHttp.MAX_BYTES) + "{\"choices\":[{\"message\":{\"content\":\"不应入库\"}}]}";
        for (ModelAdapter adapter : engines()) {
            int before = count.get();
            assertThrows(IllegalStateException.class, new Executable() {
                @Override public void execute() { adapter.chatWithKey("test-model", "规则", "本轮", "example", 120); }
            });
            assertEquals(before + 1, count.get());
        }
    }

    /** 测试批量向量的顺序还原、维度参数，以及网关独立的查询文本类型。 */
    @Test void embeddingOrderAndGateway() {
        RetrievalModel model = new RetrievalModel();
        model.id = 70L;
        model.baseUrl = route.baseUrl;
        model.dimension = 2;
        model.model = "text-embedding-3-small";
        reply = "{\"data\":[{\"index\":1,\"embedding\":[3,4]},{\"index\":0,\"embedding\":[1,2]}]}";
        CompatibleRetrievalAdapter adapter = new CompatibleRetrievalAdapter("OPENAI", json);
        List<List<Double>> result = adapter.embed(model, "example", List.of("第一行", "第二行"), false);
        assertEquals(List.of(List.of(1.0, 2.0), List.of(3.0, 4.0)), result);
        assertEquals("/v1/embeddings", path);
        assertEquals(2, last.path("dimensions").asInt());
        assertEquals("第一行", last.at("/input/0").asText());
        reply = "{\"success\":true,\"output\":{\"vectors\":[[7.0,1.5]]}}";
        CompatibleRetrievalAdapter gateway = new CompatibleRetrievalAdapter("EXTERNAL_GATEWAY", json);
        assertEquals(List.of(List.of(7.0,1.5)), gateway.embed(model, "example", List.of("问题"), true));
        assertEquals("embedding.create", last.path("capabilityCode").asText());
        assertEquals("query", last.at("/input/textType").asText());
        assertEquals("301", tenant);
    }

    /** 错位、缺失、维度错误或非数值向量不能写入索引。 */
    @Test void malformedVectorsFailClosed() throws Exception {
        for (String data : List.of("[]", "[[1],[2]]", "[[1,2],[null,3]]", "[[1,2],[1e999,1]]",
                "[{\"index\":1,\"embedding\":[1,2]},{\"index\":1,\"embedding\":[3,4]}]",
                "[{\"index\":2,\"embedding\":[1,2]},[3,4]]", "[[1,2],{\"index\":0.5,\"embedding\":[3,4]}]")) {
            JsonNode raw = json.readTree(data);
            assertThrows(IllegalStateException.class, new Executable() {
                @Override public void execute() { CompatibleRetrievalAdapter.vectors(raw, 2, 2); }
            });
        }
    }

    /** 只使用已授权的本地文档序号，忽略服务商返回的替代正文和其他字段。 */
    @Test void rerankCannotExpandTheCandidateList() {
        RetrievalModel model = new RetrievalModel();
        model.model = "rerank-v1";
        model.baseUrl = route.baseUrl;
        CompatibleRetrievalAdapter adapter = new CompatibleRetrievalAdapter("COHERE", json);
        List<String> candidates = List.of("甲", "乙");
        reply = "{\"results\":[{\"index\":1,\"relevance_score\":0.9,\"document\":{\"text\":\"其他内容\"}}]}";
        List<Map<String, Object>> result = adapter.rerank(model, "example", "问题", candidates, 1);
        assertEquals(List.of(Map.of("index", 1, "score", 0.9)), result);
        assertEquals("/v1/rerank", path);
        assertEquals(1, last.path("top_n").asInt());
        assertEquals("乙", last.at("/documents/1").asText());
        for (String rows : List.of("[]", "[{\"index\":2,\"score\":1}]", "[{\"index\":0,\"score\":\"高\"}]",
                "[{\"index\":0,\"score\":1},{\"index\":0,\"score\":0.9}]")) {
            reply = "{\"results\":" + rows + "}";
            assertThrows(IllegalStateException.class, new Executable() {
                @Override public void execute() { adapter.rerank(model, "example", "问题", candidates, 2); }
            });
        }
    }

    /**
     * 遍历目录，使用真实的适配器向本机回环服务发请求。仅验证公共协议，不代表厂商已授权模型。
     * 两套引擎各请求一次，Ollama 不传凭据，外部网关的专用报文由独立用例检查。
     */
    @Test void everyCompatibleVendorUsesTheSelectedModelAndItsOwnCredentials() {
        reply = """
                {"id":"audit","object":"chat.completion","created":101,"model":"test-model",
                 "choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"通过"}}]}
                """;
        int compatible = 0;
        for (ProviderCatalog.Provider vendor : ProviderCatalog.all()) {
            if (vendor.gateway()) continue;
            String model = vendor.example().isBlank() ? "test-model" : vendor.example();
            String credential = vendor.keyRequired() ? "fixture-" + vendor.code() : "";
            for (ModelAdapter engine : List.of(new CompatibleChatAdapter(vendor, route, model, json),
                    new SpringChatAdapter(vendor, route, json))) {
                assertEquals(vendor.code(), engine.code());
                assertEquals("通过", engine.chatWithKey(model, "指令", "验收", credential, 80), vendor.code());
                assertEquals("/v1/chat/completions", path, vendor.code());
                assertEquals(vendor.keyRequired() ? "Bearer " + credential : null, auth, vendor.code());
                assertEquals(model, last.path("model").asText(), vendor.code());
                assertFalse(last.toString().contains("fixture-"), vendor.code());
            }
            compatible++;
        }
        assertEquals(24, compatible);
        assertEquals(48, count.get());
    }

    /**
     * 对所有 OpenAI 兼容向量、兼容重排入口校验路径、参数和解析。百炼原生 SDK 与专用网关另测。
     * 向量的维数和内容必须严格匹配；重排只能回传给定文档的索引和得分。
     */
    @Test void compatibleRetrievalVendorsRoundTripThroughTheirRoutes() {
        RetrievalModel model = new RetrievalModel();
        model.baseUrl = route.baseUrl;
        model.dimension = 2;
        model.model = "fixture-vector";
        int embedding = 0;
        int rerank = 0;
        for (ProviderCatalog.Provider vendor : ProviderCatalog.all()) {
            if ("BAILIAN".equals(vendor.code()) || vendor.gateway()) continue;
            String credential = vendor.keyRequired() ? "fixture-" + vendor.code() : "";
            CompatibleRetrievalAdapter adapter = new CompatibleRetrievalAdapter(vendor.code(), json);
            if (vendor.retrievalBase("EMBEDDING") != null) {
                reply = "{\"data\":[{\"index\":0,\"embedding\":[0.8,0.6]}]}";
                assertEquals(List.of(List.of(0.8, 0.6)), adapter.embed(model, credential, List.of("标题"), false));
                assertEquals("/v1/embeddings", path, vendor.code());
                assertEquals("标题", last.at("/input/0").asText());
                assertEquals(vendor.keyRequired() ? "Bearer " + credential : null, auth, vendor.code());
                embedding++;
            }
            if (vendor.retrievalBase("RERANK") != null) {
                reply = "{\"results\":[{\"index\":1,\"relevance_score\":0.88}]}";
                assertEquals(List.of(Map.of("index", 1, "score", 0.88)),
                        adapter.rerank(model, credential, "问题", List.of("甲", "乙"), 1));
                assertEquals("/v1/rerank", path, vendor.code());
                assertEquals("Bearer " + credential, auth, vendor.code());
                rerank++;
            }
        }
        assertEquals(12, embedding);
        assertEquals(3, rerank);
    }

    /** 向量服务的错误文本和非整数状态一律拒绝，不将第三方响应内容返回给工作区。 */
    @Test void vectorStoreSharesBoundedTransportAndRejectsMalformedStatus() {
        reply = "{\"code\":0,\"data\":[1,2]}";
        assertEquals(2, ModelHttp.vectorData(json, route.baseUrl, "fixture-vector", Map.of()).size());
        assertEquals("Bearer fixture-vector", auth);
        for (String code : List.of("\"0\"", "false", "null", "0.5", "2147483648", "1")) {
            reply = "{\"code\":" + code + ",\"message\":\"forbidden-response\"}";
            IllegalStateException failure = assertThrows(IllegalStateException.class, new Executable() {
                @Override public void execute() { ModelHttp.vectorData(json, route.baseUrl, "fixture-vector", Map.of()); }
            });
            assertFalse(failure.getMessage().contains("forbidden-response"));
        }
    }
}
