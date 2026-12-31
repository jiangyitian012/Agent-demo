package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import okhttp3.Response;
import okio.BufferedSource;

/**
 * OpenAI 兼容协议的直连实现。不同厂商共享消息组装、流式结束校验和函数调用解析。
 * <p>
 * 模型只能返回计划。外部工具由图中独立的确认节点处理，本类不会执行模型建议的函数。
 */
public abstract class OpenAiCompatibleAdapter implements ModelAdapter {
    private final String url;
    private final String key;
    private final ObjectMapper json;
    private final int timeout;
    private final boolean keyRequired;

    /** 历史三个适配器仍使用平台给定的默认地址和 120 秒超时。 */
    protected OpenAiCompatibleAdapter(String url, String key, ObjectMapper json) {
        this(url, key, json, 120, true);
    }

    /** 按路由设置每次调用的时限和认证要求，连接池不会保留任何认证头。 */
    protected OpenAiCompatibleAdapter(String url, String key, ObjectMapper json, int timeout, boolean keyRequired) {
        this.url = url;
        this.key = key;
        this.json = json;
        this.timeout = timeout;
        this.keyRequired = keyRequired;
    }

    /**
     * 检查服务商是否允许免密，或者旧配置是否已有默认凭据。
     * <p>
     * 该判断不发网络请求。实际运行时仍需从当前租户读取指定配置并校验密钥来源。
     *
     * @return 协议允许免密或已有非空默认凭据时返回 true
     */
    public boolean configured() { return !keyRequired || key != null && !key.isBlank(); }

    /** 仅平台旧配置允许没有传入凭据时使用原有默认值。 */
    private String credential(String supplied) {
        String selected = supplied == null ? key : supplied;
        if (keyRequired && (selected == null || selected.isBlank()))
            throw new IllegalStateException(code() + " 未配置 API Key，请在模型配置中填写");
        return selected;
    }

    public String chat(String model, String system, String message) {
        return chatWithKey(model, system, message, null, 2048);
    }

    /** 单轮调用沿用多轮消息协议，避免将用户输入提升为系统指令。 */
    public String chatWithKey(String model, String system, String message, String apiKey, int maxTokens) {
        return chatMessagesWithKey(model, system, List.of(Map.of("role", "user", "content", message)), apiKey, maxTokens);
    }

    /** 控制输出预算。部分 OpenAI 推理模型只接受 max_completion_tokens。 */
    private Map<String, Object> payload(String model, List<Map<String, Object>> messages, int limit, boolean stream) {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("model", model);
        data.put("messages", messages);
        data.put("stream", stream);
        data.put(completionBudget(code(), model) ? "max_completion_tokens" : "max_tokens", limit);
        customize(data);
        return data;
    }

    /** 两种客户端共享模型输出参数选择规则。 */
    static boolean completionBudget(String code, String model) {
        return "OPENAI".equals(code) && model.matches("(?i)^(o[134]|gpt-5).*");
    }

    /** 非流式调用必须获得真实文本，记录用量和结束原因，不将厂商原始报错回显给浏览器。 */
    public String chatMessagesWithKey(String model, String system, List<Map<String, String>> messages,
            String apiKey, int maxTokens) {
        Map<String, Object> data = payload(model, requestMessages(system, messages), maxTokens, false);
        customizeThinking(data);
        JsonNode body = ModelHttp.post(json, url, credential(apiKey), data, timeout, Map.of());
        ModelCallContext.record(model, body.path("usage"));
        JsonNode choice = body.path("choices").path(0);
        String finish = choice.path("finish_reason").asText("");
        ModelCallContext.finish(finish);
        ModelCallContext.recordThought(choice.path("message").path("reasoning_content").asText(""));
        JsonNode content = choice.path("message").path("content");
        if (!content.isTextual() || content.asText().isBlank()) throw new IllegalStateException(code() + " 未返回文本");
        return content.asText() + ("length".equals(finish) ? "\n（模型输出达到长度上限，内容可能尚未完成。）" : "");
    }

    /**
     * 在发出首段文字后禁止重新请求；没有结束标识时抛错，图不能提交半截回复。
     * @param messages 按时间排序的已授权对话历史与本轮输入
     * @return 完整回复，供检查点、用量和记忆提交节点使用
     */
    public String streamMessagesWithKey(String model, String system, List<Map<String, String>> messages,
            String apiKey, int maxTokens) {
        Map<String, Object> data = payload(model, requestMessages(system, messages), maxTokens, true);
        customizeThinking(data);
        if (List.of("DEEPSEEK", "BAILIAN", "OPENAI").contains(code()))
            data.put("stream_options", Map.of("include_usage", true));
        try (Response response = ModelHttp.open(json, url, credential(apiKey), data, timeout, Map.of())) {
            BufferedSource source = response.body().source();
            StringBuilder reply = new StringBuilder();
            int size = 0;
            while (!source.exhausted()) {
                String line = source.readUtf8LineStrict(1024 * 1024);
                size += line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 1;
                if (size > ModelHttp.MAX_BYTES) throw new IllegalStateException("模型流式响应过长");
                if (!line.startsWith("data:")) continue;
                String value = line.substring(5).trim();
                if (value.isBlank()) continue;
                if ("[DONE]".equals(value)) {
                    if (!reply.isEmpty()) return reply.toString();
                    break;
                }
                JsonNode event = json.readTree(value);
                if (event == null || event.hasNonNull("error")) throw new IllegalStateException(code() + " 流式调用失败");
                ModelCallContext.record(model, event.path("usage"));
                JsonNode choice = event.path("choices").path(0);
                ModelCallContext.finish(choice.path("finish_reason").asText(""));
                ModelCallContext.recordThought(choice.path("delta").path("reasoning_content").asText(""));
                String part = choice.path("delta").path("content").asText("");
                if (!part.isEmpty()) {
                    reply.append(part);
                    ModelCallContext.emit(part);
                }
            }
            throw new IllegalStateException(code() + " 流式回复未完整结束");
        } catch (java.io.IOException error) {
            throw ModelUnavailableException.classify(error, code() + " 流式调用超时或中断");
        }
    }

    /** 读取本轮允许的函数定义和先前工具结果，获取下一步候选操作。 */
    public Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        return toolRequest(model, messages, tools, apiKey, maxTokens, false);
    }

    /** 仅语义规划优先采用低随机性，普通工具和回答不改变厂商默认温度。 */
    public Map<String, Object> toolPlanWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        return toolRequest(model, messages, tools, apiKey, maxTokens, true);
    }

    /** 两种规划均传递完整函数调用 ID，由上层按目录与参数约束验证。 */
    private Map<String, Object> toolRequest(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens, boolean planning) {
        Map<String, Object> data = payload(model, messages, maxTokens, false);
        data.put("tools", tools);
        data.put("tool_choice", "auto");
        if (planning && !completionBudget(code(), model)) data.put("temperature", 0);
        JsonNode body = ModelHttp.post(json, url, credential(apiKey), data, timeout, Map.of());
        ModelCallContext.record(model, body.path("usage"));
        JsonNode message = body.path("choices").path(0).path("message");
        if (!message.isObject()) throw new IllegalStateException(code() + " 未返回工具规划结果");
        return json.convertValue(message, Map.class);
    }

    /** 厂商可补充协议兼容参数，不能修改请求目的地址。 */
    protected void customize(Map<String, Object> payload) {}

    /** 图片只拼入本轮最后一条用户消息，不写入历史或规划请求。 */
    protected static List<Map<String, Object>> requestMessages(String system, List<Map<String, String>> messages) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        result.add(Map.of("role", "system", "content", system));
        List<String> images = ModelCallContext.attachmentImages();
        for (int index = 0; index < messages.size(); index++) {
            Map<String, String> message = messages.get(index);
            String role = message.get("role"); String content = message.get("content");
            if (!List.of("user", "assistant").contains(role) || content == null)
                throw new IllegalArgumentException("对话消息格式无效");
            Object body = content;
            if (!images.isEmpty() && index == messages.size() - 1 && "user".equals(role)) {
                List<Map<String, Object>> parts = new ArrayList<Map<String, Object>>();
                parts.add(Map.of("type", "text", "text", content));
                for (String image : images) parts.add(Map.of("type", "image_url", "image_url", Map.of("url", image)));
                body = parts;
            }
            result.add(Map.of("role", role, "content", body));
        }
        return result;
    }

    /**
     * 将最终回答阶段的可选思考开关转换成服务商对应的请求字段。
     *
     * @param payload 待发送的请求字段映射
     */
    /** 只在回答阶段使用调用方指定的思考选项，避免将思考设置误传给其他厂商。 */
    private void customizeThinking(Map<String, Object> payload) {
        Boolean enabled = ModelCallContext.thinkingOverride();
        if (enabled == null) return;
        if ("DEEPSEEK".equals(code())) payload.put("thinking", Map.of("type", enabled ? "enabled" : "disabled"));
        else if ("BAILIAN".equals(code())) payload.put("enable_thinking", enabled);
        else if (enabled) throw new IllegalArgumentException("当前模型暂不支持指定思考模式");
    }
}
