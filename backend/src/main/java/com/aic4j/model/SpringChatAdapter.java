package com.aic4j.model;

import com.aic4j.entity.ModelRoute;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.model.NoopApiKey;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Spring AI 适配器。对话和流式生成使用 ChatModel，函数定义使用 FunctionTool。
 * <p>
 * 关闭 Spring AI 内部工具执行，保留工具名称、参数及调用标识交还 LangGraph4j。
 * SDK 只持有本次请求的密钥，共享的 HTTP 客户端没有租户状态、Cookie 和重定向。
 */
public final class SpringChatAdapter implements ModelAdapter {
    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build();
    private final ProviderCatalog.Provider vendor;
    private final ModelRoute route;
    private final ObjectMapper json;

    /** 每次请求使用已经过出站策略校验的路由，不将动态模型注册成全局 Bean。 */
    public SpringChatAdapter(ProviderCatalog.Provider vendor, ModelRoute route, ObjectMapper json) {
        this.vendor = vendor;
        this.route = route;
        this.json = json;
    }

    /**
     * 保留实际厂商的编码，切换执行引擎时不改变凭据归属。
     * @return 模型目录中的厂商编码
     */
    public String code() { return vendor.code(); }

    /**
     * 只读取当前路由快照的启用状态。密钥、目标地址和当前租户已在选取模型时独立验证。
     * @return 路由显式启用时返回 true，不表示上游已通过在线测试
     */
    public boolean configured() { return Boolean.TRUE.equals(route.enabled); }

    /** 入口总是要求调用方明确提供租户凭据，无需密钥的服务除外。 */
    public String chat(String model, String system, String message) {
        return chatWithKey(model, system, message, "", 2048);
    }

    /**
     * 把单轮消息转成通用消息序列，沿用多轮对话的限时、响应解析和用量记录。
     *
     * @param model 本次请求选择的模型标识
     * @param system 系统指令，独立于用户输入
     * @param message 本轮用户原话
     * @param key 与本次路由一起读取的租户凭据，不得记录或写入图状态
     * @param maxTokens 允许生成的最大令牌数
     * @return 模型返回的助理正文
     */
    public String chatWithKey(String model, String system, String message, String key, int maxTokens) {
        return chatMessagesWithKey(model, system, List.of(Map.of("role", "user", "content", message)), key, maxTokens);
    }

    /**
     * 创建一次调用使用的 ChatModel。
     * @param tools 本轮图允许声明的工具，空集合表示只生成回答
     * @param planning 是否为语义规划，只有该阶段降低温度
     * @return 禁止框架自动执行工具和自动重试的模型
     */
    private OpenAiChatModel client(String model, String key, int maxTokens,
            List<Map<String, Object>> tools, boolean planning) {
        URI url = URI.create(vendor.chatEndpoint(route.baseUrl, model));
        Duration timeout = Duration.ofSeconds(route.timeoutSeconds);
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(CLIENT);
        factory.setReadTimeout(timeout);
        JdkClientHttpConnector connector = new JdkClientHttpConnector(CLIENT);
        connector.setReadTimeout(timeout);
        SpringModelGuard guard = new SpringModelGuard();
        OpenAiApi.Builder api = OpenAiApi.builder().baseUrl(url.getScheme() + "://" + url.getRawAuthority())
                .completionsPath(url.getRawPath()).restClientBuilder(RestClient.builder().requestFactory(factory).requestInterceptor(guard))
                .webClientBuilder(WebClient.builder().clientConnector(connector).filter(guard));
        if (key == null || key.isBlank()) {
            if (vendor.keyRequired()) throw new IllegalArgumentException("该模型需要 API Key");
            api.apiKey(new NoopApiKey());
        } else api.apiKey(key);

        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder().model(model)
                .internalToolExecutionEnabled(false);
        if (OpenAiCompatibleAdapter.completionBudget(code(), model)) options.maxCompletionTokens(maxTokens);
        else {
            options.maxTokens(maxTokens);
            if (planning) options.temperature(0.0);
        }
        if (!tools.isEmpty()) {
            List<OpenAiApi.FunctionTool> functions = new ArrayList<OpenAiApi.FunctionTool>();
            for (Map<String, Object> tool : tools) {
                JsonNode function = json.valueToTree(tool.get("function"));
                functions.add(new OpenAiApi.FunctionTool(new OpenAiApi.FunctionTool.Function(
                        function.path("description").asText(), function.path("name").asText(),
                        function.path("parameters").toString())));
            }
            options.tools(functions).toolChoice("auto");
        }
        Boolean thinking = tools.isEmpty() ? ModelCallContext.thinkingOverride() : null;
        if ("DEEPSEEK".equals(code()) || "GLM".equals(code()))
            options.extraBody(Map.of("thinking", Map.of("type", Boolean.TRUE.equals(thinking) ? "enabled" : "disabled")));
        else if ("BAILIAN".equals(code()) && thinking != null) options.extraBody(Map.of("enable_thinking", thinking));
        else if (Boolean.TRUE.equals(thinking)) throw new IllegalArgumentException("当前厂商不支持指定思考模式");
        return OpenAiChatModel.builder().openAiApi(api.build()).defaultOptions(options.build())
                .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
    }

    /** 转换短期会话和已由附件服务校验过的图片，不从外部 URL 二次下载附件。 */
    private Prompt prompt(String system, List<Map<String, String>> history) {
        List<Message> messages = new ArrayList<Message>();
        messages.add(new SystemMessage(system));
        for (int i = 0; i < history.size(); i++) {
            Map<String, String> row = history.get(i);
            if ("assistant".equals(row.get("role"))) messages.add(new AssistantMessage(row.get("content")));
            else if ("user".equals(row.get("role"))) {
                UserMessage.Builder user = UserMessage.builder().text(row.get("content"));
                if (i == history.size() - 1) {
                    List<Media> media = new ArrayList<Media>();
                    for (String image : ModelCallContext.attachmentImages()) {
                        int delimiter = image.indexOf(";base64,");
                        if (!image.startsWith("data:image/") || delimiter < 0)
                            throw new IllegalArgumentException("图片需要经过附件校验");
                        media.add(Media.builder().mimeType(MimeTypeUtils.parseMimeType(image.substring(5, delimiter)))
                                .data((Object) image).build());
                    }
                    if (!media.isEmpty()) user.media(media);
                }
                messages.add(user.build());
            } else throw new IllegalArgumentException("不支持的消息角色");
        }
        return new Prompt(messages);
    }

    /** 同步调用只保留文本和计量信息，SDK 的异常正文不得返回应用层。 */
    public String chatMessagesWithKey(String model, String system, List<Map<String, String>> messages,
            String key, int maxTokens) {
        OpenAiChatModel client = client(model, key, maxTokens, List.of(), false);
        ChatResponse response = call(client, prompt(system, messages));
        recordUsage(model, response);
        Generation generation = response.getResult();
        String text = generation.getOutput().getText();
        if (text == null || text.isBlank()) throw new IllegalStateException("模型未返回文本");
        String finish = finish(generation);
        return text + ("length".equals(finish) ? "\n（模型输出达到长度上限，内容可能尚未完成。）" : "");
    }

    /** SDK 流在当前图线程逐段消费，保留用量和租户上下文。未收到完成原因时拒绝提交。 */
    public String streamMessagesWithKey(String model, String system, List<Map<String, String>> messages,
            String key, int maxTokens) {
        OpenAiChatModel client = client(model, key, maxTokens, List.of(), false);
        Prompt prompt = prompt(system, messages);
        StringBuilder text = new StringBuilder();
        ChatResponse usage = null;
        boolean done = false;
        Duration timeout = Duration.ofSeconds(route.timeoutSeconds);
        try {
            for (ChatResponse response : client.stream(prompt).timeout(timeout).take(timeout).toIterable(1)) {
                if (response.getMetadata().getUsage() != null && response.getMetadata().getUsage().getTotalTokens() > 0)
                    usage = response;
                Generation generation = response.getResult();
                if (generation == null) continue;
                if (!finish(generation).isBlank()) done = true;
                String part = generation.getOutput().getText();
                if (part == null || part.isEmpty()) continue;
                if (text.length() + part.length() > 1024 * 1024) throw new IllegalStateException("回复过长");
                text.append(part);
                ModelCallContext.emit(part);
            }
        } catch (RuntimeException error) {
            throw ModelUnavailableException.classify(error, code() + " 流式响应中断或超时");
        }
        if (!done || text.isEmpty()) throw new IllegalStateException(code() + " 流式回复未完整结束");
        if (usage != null) recordUsage(model, usage);
        return text.toString();
    }

    /** 规划和实际工具选择均不加载本地回调，防止 SDK 自动执行业务操作。 */
    public Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String key, int maxTokens) {
        return propose(model, messages, tools, key, maxTokens, false);
    }

    /**
     * 请求模型提交联合计划。原生工具选择和 JSON 回退都必须经过图的本地裁决。
     * <p>
     * 这里只收集模型建议，不注册可执行回调。实际外部动作必须通过工具节点进行授权与确认。
     *
     * @param model 已绑定的模型标识
     * @param messages 当前用户允许使用的历史、问题和规划指令
     * @param tools 本轮允许模型提交的规划函数定义
     * @param key 当前租户和服务地址对应的密钥
     * @param maxTokens 规划结果的输出上限
     * @return 含角色、正文和可选 tool_calls 的消息，供规划器解析
     */
    public Map<String, Object> toolPlanWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String key, int maxTokens) {
        return propose(model, messages, tools, key, maxTokens, true);
    }

    /** 将模型建议转换成平台统一的工具计划，保留多项调用的顺序与各自的标识。 */
    private Map<String, Object> propose(String model, List<Map<String, Object>> history,
            List<Map<String, Object>> tools, String key, int maxTokens, boolean planning) {
        ChatResponse response = call(client(model, key, maxTokens, tools, planning), toolPrompt(history));
        recordUsage(model, response);
        AssistantMessage message = response.getResult().getOutput();
        List<Map<String, Object>> calls = new ArrayList<Map<String, Object>>();
        for (AssistantMessage.ToolCall tool : message.getToolCalls()) {
            calls.add(Map.of("id", tool.id(), "type", "function",
                    "function", Map.of("name", tool.name(), "arguments", tool.arguments())));
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("role", "assistant");
        result.put("content", message.getText() == null ? "" : message.getText());
        if (!calls.isEmpty()) result.put("tool_calls", calls);
        return result;
    }

    /** 将已确认的工具回包按 tool_call_id 与原函数关联，禁止孤立结果混入历史。 */
    private Prompt toolPrompt(List<Map<String, Object>> history) {
        List<Message> messages = new ArrayList<Message>();
        Map<String, String> functions = new HashMap<String, String>();
        for (Map<String, Object> data : history) {
            JsonNode item = json.valueToTree(data);
            String role = item.path("role").asText();
            String content = item.path("content").asText("");
            if ("system".equals(role)) messages.add(new SystemMessage(content));
            else if ("user".equals(role)) messages.add(new UserMessage(content));
            else if ("assistant".equals(role)) {
                List<AssistantMessage.ToolCall> calls = new ArrayList<AssistantMessage.ToolCall>();
                for (JsonNode node : item.path("tool_calls")) {
                    String id = node.path("id").asText();
                    String name = node.path("function").path("name").asText();
                    functions.put(id, name);
                    calls.add(new AssistantMessage.ToolCall(id, "function", name,
                            node.path("function").path("arguments").asText()));
                }
                messages.add(AssistantMessage.builder().content(content).toolCalls(calls).build());
            } else if ("tool".equals(role)) {
                String id = item.path("tool_call_id").asText();
                String name = functions.remove(id);
                if (name == null) throw new IllegalArgumentException("工具回包缺少对应的调用记录");
                messages.add(ToolResponseMessage.builder().responses(List.of(
                        new ToolResponseMessage.ToolResponse(id, name, content))).build());
            } else throw new IllegalArgumentException("工具规划消息角色无效");
        }
        return new Prompt(messages);
    }

    /** 屏蔽厂商回包和请求头，只给出稳定的错误提示。 */
    private ChatResponse call(OpenAiChatModel client, Prompt prompt) {
        try {
            ChatResponse response = client.call(prompt);
            if (response == null || response.getResult() == null) throw new IllegalStateException("空响应");
            return response;
        } catch (RuntimeException error) {
            throw ModelUnavailableException.classify(error, code() + " 调用失败，请检查模型、密钥、地址及额度");
        }
    }

    /** Spring AI 返回的结束原因统一转为现有小写编码。 */
    private String finish(Generation result) {
        String reason = result.getMetadata().getFinishReason();
        if (reason == null || reason.isBlank() || "null".equalsIgnoreCase(reason)) return "";
        reason = reason.toLowerCase(Locale.ROOT);
        ModelCallContext.finish(reason);
        return reason;
    }

    /** 每次调用最多累计一次上游给出的真实用量。 */
    private void recordUsage(String model, ChatResponse response) {
        Usage usage = response.getMetadata().getUsage();
        if (usage != null && usage.getPromptTokens() != null && usage.getCompletionTokens() != null)
            ModelCallContext.record(model, json.valueToTree(Map.of("prompt_tokens", usage.getPromptTokens(),
                    "completion_tokens", usage.getCompletionTokens())));
    }
}
