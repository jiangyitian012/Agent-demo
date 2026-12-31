package com.aic4j.model;

import com.aic4j.entity.ModelRoute;
import com.aic4j.security.TenantContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 外部 AI 能力网关适配器。
 * <p>
 * 网关提供统一的能力调用地址。租户、智能体和配置编号只取自本地鉴权上下文，
 * 网关密钥只放在认证头。网关返回单个完成帧时，流式客户端也只收到一个完整片段。
 */
public final class GatewayAdapter implements ModelAdapter {
    private final ModelRoute route;
    private final ObjectMapper json;

    /** 一个实例仅服务于一个已校验的租户路由，避免跨租户缓存凭据。 */
    public GatewayAdapter(ModelRoute route, ObjectMapper json) {
        this.route = route;
        this.json = json;
    }

    /** 对应模型配置中的独立网关编码。 */
    public String code() { return "EXTERNAL_GATEWAY"; }

    /** 该适配器不读取全局密钥。 */
    public boolean configured() { return false; }

    /** 直接调用没有租户密钥，拒绝绕过模型服务。 */
    public String chat(String model, String system, String message) {
        throw new IllegalStateException("外部网关需要租户模型配置");
    }

    /** 将单轮请求转为标准消息序列。 */
    public String chatWithKey(String model, String system, String message, String key, int limit) {
        return chatMessagesWithKey(model, system, List.of(Map.of("role", "user", "content", message)), key, limit);
    }

    /** 普通对话保留完整角色和附件结构。 */
    public String chatMessagesWithKey(String model, String system, List<Map<String, String>> messages,
            String key, int limit) {
        return reply(model, system, messages, key, limit, false);
    }

    /** 仅在收到完整的网关结果后，才向浏览器发送内容。 */
    public String streamMessagesWithKey(String model, String system, List<Map<String, String>> messages,
            String key, int limit) {
        return reply(model, system, messages, key, limit, true);
    }

    /** 接受网关返回的文本或标准消息对象，禁止把未知响应结构直接当作回答。 */
    private String reply(String model, String system, List<Map<String, String>> messages,
            String key, int limit, boolean stream) {
        Map<String, Object> input = Map.of("messages", OpenAiCompatibleAdapter.requestMessages(system, messages));
        JsonNode output = invoke(json, route.baseUrl, route.id, model, stream ? "chat.stream" : "chat.generate",
                key, route.timeoutSeconds, input, limit);
        String content = output.isTextual() ? output.asText() : output.path("text").asText("");
        if (content.isBlank()) content = output.path("content").asText("");
        if (content.isBlank()) content = output.path("message").path("content").asText("");
        if (content.isBlank()) throw new IllegalStateException("网关未返回有效回答");
        ModelCallContext.finish(output.path("finishReason").asText("stop"));
        if (stream) ModelCallContext.emit(content);
        return content;
    }

    /** 只接收函数调用建议；工具的参数校验、确认及执行仍在本地图中完成。 */
    public Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String key, int limit) {
        JsonNode output = invoke(json, route.baseUrl, route.id, model, "chat.generate", key, route.timeoutSeconds,
                Map.of("messages", messages, "tools", tools, "tool_choice", "auto"), limit);
        JsonNode message = output.has("message") ? output.path("message") : output;
        if (!message.isObject() || !(message.path("tool_calls").isArray() || message.path("content").isTextual()))
            throw new IllegalStateException("网关未返回函数调用消息");
        return json.convertValue(message, new TypeReference<Map<String, Object>>() {});
    }

    /**
     * 对话和向量共用能力调用信封。失败时不自动切换模型，避免把内容发往未授权地址。
     * @param base 通过平台主机校验的地址
     * @param config 租户配置编号
     * @param capability 网关能力编码
     * @param input 已授权的消息或待向量化文本
     * @param limit 输出上限，向量调用为零
     * @return 网关完成帧中的业务结果
     */
    static JsonNode invoke(ObjectMapper json, String base, long config, String model, String capability,
            String key, int timeout, Map<String, Object> input, int limit) {
        String id = UUID.randomUUID().toString();
        Map<String, String> headers = Map.of("traceId", id, "requestId", id, "auditId", id,
                "capabilityCode", capability, "tenantId", String.valueOf(TenantContext.require()),
                "agentId", String.valueOf(ModelCallContext.agentId()), "callerService", "ai-center-langgraph4j",
                "sceneCode", "ai.external");
        Map<String, Object> body = new LinkedHashMap<String, Object>(headers);
        body.put("input", input);
        body.put("context", Map.of("configId", config, "modelAlias", model, "modelType",
                "embedding.create".equals(capability) ? "embedding" : "chat"));
        body.put("stream", "chat.stream".equals(capability));
        body.put("timeoutMs", timeout * 1000);
        if (limit > 0) body.put("maxTokens", limit);
        String endpoint = ProviderCatalog.require("EXTERNAL_GATEWAY").chatEndpoint(base, model);
        JsonNode response = ModelHttp.post(json, endpoint, key, body, timeout, headers);
        if (!response.path("success").asBoolean(false) || !response.path("streamDone").asBoolean(true)
                || !response.hasNonNull("output") || !id.equals(response.path("requestId").asText(id)))
            throw new IllegalStateException("网关调用失败、请求编号不符或结果不完整");
        JsonNode usage = response.path("usage");
        if (usage.has("inputTokens") && usage.has("outputTokens"))
            usage = json.createObjectNode().put("prompt_tokens", usage.path("inputTokens").asLong())
                    .put("completion_tokens", usage.path("outputTokens").asLong());
        ModelCallContext.record(model, usage);
        return response.path("output");
    }
}
