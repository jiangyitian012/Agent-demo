package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 为模型服务商提供 OpenAI 兼容的文本对话、流式输出和工具规划请求。
 * 子类提供服务商编码和必要的请求字段；模型用量与最终思考过程交给当前调用上下文统计。
 */
public abstract class OpenAiCompatibleAdapter implements ModelAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenAiCompatibleAdapter.class);
    private final String url;
    private final String key;
    private final ObjectMapper json;
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /**
     * 保存服务地址、默认密钥和 JSON 工具，供具体服务商适配器复用。
     *
     * @param url 对话接口地址
     * @param key 可被调用参数覆盖的默认模型密钥
     * @param json JSON 序列化和解析工具
     */
    protected OpenAiCompatibleAdapter(String url, String key, ObjectMapper json) {
        this.url = url;
        this.key = key;
        this.json = json;
    }

    /**
     * 检查适配器是否配置了非空默认密钥。
     *
     * @return 默认密钥非空时为 true
     */
    public boolean configured() {
        return key != null && !key.isBlank();
    }

    /**
     * 对非流式模型请求设置覆盖响应正文的时间上限。
     * <p>部分服务商会先返回响应头，再持续发送空白字符等待生成。仅设置请求头超时
     * 不能约束这种情况。超时或调用线程中断时取消本次请求，防止后台继续占用连接。
     *
     * @param request 已设置服务商地址、凭据与超时时间的单次请求
     * @return 完整的模型响应，状态码仍由调用方检查
     * @throws InterruptedException 调用线程被取消
     * @throws java.io.IOException 请求超时或底层传输失败
     */
    private HttpResponse<String> readFullResponse(HttpRequest request)
            throws InterruptedException, java.io.IOException {
        var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            long timeout = request.timeout().orElse(Duration.ofSeconds(120)).toMillis();
            return pending.get(timeout, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            pending.cancel(true);
            throw new java.net.http.HttpTimeoutException("模型未在时限内返回完整响应");
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            throw interrupted;
        } catch (java.util.concurrent.ExecutionException failed) {
            throw new java.io.IOException("模型响应读取失败", failed.getCause());
        }
    }

    /**
     * 使用默认密钥和 2048 的输出 Token 上限，发送一条用户消息。
     *
     * @param model 服务商模型名称
     * @param system 系统提示词
     * @param message 用户输入
     * @return 模型回答文本
     */
    public String chat(String model, String system, String message) {
        return chatWithKey(model, system, message, null, 2048);
    }

    /**
     * 使用指定或默认密钥发送一条用户消息，复用多消息对话实现。
     *
     * @param model 服务商模型名称
     * @param system 系统提示词
     * @param message 用户输入
     * @param apiKey 可选的本次模型密钥；为空时使用默认密钥
     * @param maxTokens 最大输出 Token 数
     * @return 模型回答文本
     */
    public String chatWithKey(
            String model, String system, String message, String apiKey, int maxTokens) {
        return chatMessagesWithKey(model, system, List.of(Map.of("role", "user", "content", message)), apiKey, maxTokens);
    }

    /**
     * 构造非流式聊天请求并读取首个回答，记录实际用量、结束原因和可用的思考内容。
     * 输出因长度限制结束时附加不完整提示；密钥和请求正文不主动写入日志。
     *
     * @param model 服务商模型名称
     * @param system 系统提示词
     * @param messages 按顺序排列的用户和助手消息
     * @param apiKey 可选的本次模型密钥；为空时使用默认密钥
     * @param maxTokens 最大输出 Token 数
     * @return 非空模型回答文本
     */
    public String chatMessagesWithKey(
            String model, String system, List<Map<String, String>> messages, String apiKey, int maxTokens) {
        String activeKey = apiKey == null || apiKey.isBlank() ? key : apiKey;
        if (activeKey == null || activeKey.isBlank())
            throw new IllegalStateException(code() + " 未配置 API Key，请在模型配置中填写");
        try {
            Map<String, Object> payload = new LinkedHashMap<String, Object>();
            payload.put("model", model);
            payload.put("stream", false);
            payload.put("max_tokens", maxTokens);
            List<Map<String, Object>> requestMessages = requestMessages(system, messages);
            payload.put("messages", requestMessages);
            customize(payload);
            customizeThinking(payload);
            String body = json.writeValueAsString(payload);
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(120))
                            .header("Content-Type", "application/json")
                            .header("Authorization", "Bearer " + activeKey)
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build();
            HttpResponse<String> response = readFullResponse(request);
            // 仅重试一次未取得有效响应的纯文本推理。工具、流式传输、鉴权和配额错误不重放。
            int status = response.statusCode();
            if (status == 500 || status == 502 || status == 503 || status == 504) {
                LOGGER.warn("{} 非流式文本推理暂时不可用，HTTP {}，将重试一次", code(), status);
                Thread.sleep(700);
                response = readFullResponse(request);
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(
                        code() + " 返回 HTTP " + response.statusCode() + "，请检查模型、密钥、余额和权限");
            }
            JsonNode responseJson = json.readTree(response.body());
            ModelCallContext.record(model, responseJson.path("usage"));
            JsonNode choice = responseJson.path("choices").path(0);
            ModelCallContext.finish(choice.path("finish_reason").asText(""));
            ModelCallContext.recordThought(choice.path("message").path("reasoning_content").asText(""));
            JsonNode content = choice.path("message").path("content");
            if (!content.isTextual() || content.asText().isBlank())
                throw new IllegalStateException(code() + " 未返回文本");
            String text = content.asText();
            if ("length".equals(choice.path("finish_reason").asText()))
                text += "\n（模型输出达到长度上限，内容可能尚未完成。）";
            return text;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(code() + " 调用已中断", error);
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            // 只记录异常元信息，不记录密钥、请求正文或用户对话内容。
            LOGGER.warn(
                    "{} 调用遇到异常，异常类型：{}，原因：{}",
                    code(),
                    error.getClass().getSimpleName(),
                    error.getMessage(),
                    error);
            throw new IllegalStateException(code() + " 调用失败，请检查网络与服务地址", error);
        }
    }

    /**
     * 逐条读取上游 SSE，将回答增量交给当前调用上下文，并累计返回完整文本。
     * 未收到结束标记或没有回答内容时报告失败，避免把中断的半截文本当作完整回答。
     *
     * @param model 服务商模型名称
     * @param system 系统提示词
     * @param messages 按顺序排列的用户和助手消息
     * @param apiKey 可选的本次模型密钥；为空时使用默认密钥
     * @param maxTokens 最大输出 Token 数
     * @return 所有回答增量拼接后的文本
     */
    public String streamMessagesWithKey(
            String model, String system, List<Map<String, String>> messages, String apiKey, int maxTokens) {
        String activeKey = apiKey == null || apiKey.isBlank() ? key : apiKey;
        if (activeKey == null || activeKey.isBlank()) throw new IllegalStateException(code() + " 未配置 API Key");
        try {
            Map<String, Object> payload = new LinkedHashMap<String, Object>();
            payload.put("model", model); payload.put("stream", true); payload.put("max_tokens", maxTokens);
            if (!"GLM".equals(code())) payload.put("stream_options", Map.of("include_usage", true));
            List<Map<String, Object>> requestMessages = requestMessages(system, messages);
            payload.put("messages", requestMessages); customize(payload); customizeThinking(payload);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json").header("Authorization", "Bearer " + activeKey)
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                response.body().close();
                throw new IllegalStateException(code() + " 返回 HTTP " + response.statusCode());
            }
            StringBuilder result = new StringBuilder(); boolean ended = false;
            try (InputStream body = response.body(); BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) { ended = true; break; }
                    if (data.isEmpty()) continue;
                    JsonNode event = json.readTree(data);
                    if (event.hasNonNull("error")) throw new IllegalStateException(code() + " 流式调用失败");
                    ModelCallContext.record(model, event.path("usage"));
                    JsonNode choice = event.path("choices").path(0);
                    String finish = choice.path("finish_reason").asText("");
                    if (!finish.isBlank() && !"null".equals(finish)) ModelCallContext.finish(finish);
                    ModelCallContext.recordThought(choice.path("delta").path("reasoning_content").asText(""));
                    JsonNode part = choice.path("delta").path("content");
                    if (part.isTextual() && !part.asText().isEmpty()) {
                        result.append(part.asText()); ModelCallContext.emit(part.asText());
                    }
                }
            }
            if (!ended || result.length() == 0) throw new IllegalStateException(code() + " 流式回复未完整结束");
            return result.toString();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IllegalStateException(code() + " 调用已中断", error);
        } catch (IllegalArgumentException | IllegalStateException error) { throw error; }
        catch (Exception error) {
            LOGGER.warn("{} 流式调用失败，异常类型：{}", code(), error.getClass().getSimpleName());
            throw new IllegalStateException(code() + " 流式调用失败，请检查网络与服务地址", error);
        }
    }

    /**
     * 使用非流式请求执行一次工具调用步骤；最终回答可由后续独立请求生成。
     *
     * @param model 服务商模型名称
     * @param messages 已组装的对话和工具结果消息
     * @param tools 提供给模型选择的工具定义
     * @param apiKey 可选的本次模型密钥
     * @param maxTokens 最大输出 Token 数
     * @return 模型返回的消息字段，可能包含 tool_calls
     */
    public Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        return toolRequest(model, messages, tools, apiKey, maxTokens, false);
    }

    /**
     * 使用非流式请求生成工具计划，并将采样温度设置为 0。
     *
     * @param model 服务商模型名称
     * @param messages 已组装的对话消息
     * @param tools 提供给模型选择的工具定义
     * @param apiKey 可选的本次模型密钥
     * @param maxTokens 最大输出 Token 数
     * @return 模型返回的消息字段，可能包含 tool_calls
     */
    public Map<String, Object> toolPlanWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        return toolRequest(model, messages, tools, apiKey, maxTokens, true);
    }

    /**
     * 构造非流式工具请求，要求模型自动选择工具，解析首个消息并记录实际用量。
     *
     * @param model 服务商模型名称
     * @param messages 已组装的对话消息
     * @param tools 允许模型选择的工具定义
     * @param apiKey 可选的本次模型密钥；为空时使用默认密钥
     * @param maxTokens 最大输出 Token 数
     * @param planning true 时将采样温度设置为 0
     * @return 首个模型消息的字段映射
     */
    private Map<String, Object> toolRequest(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens, boolean planning) {
        String activeKey = apiKey == null || apiKey.isBlank() ? key : apiKey;
        if (activeKey == null || activeKey.isBlank()) throw new IllegalStateException(code() + " 未配置 API Key");
        try {
            Map<String, Object> payload = new LinkedHashMap<String, Object>();
            payload.put("model", model); payload.put("stream", false); payload.put("max_tokens", maxTokens);
            payload.put("messages", messages); payload.put("tools", tools); payload.put("tool_choice", "auto");
            if (planning) payload.put("temperature", 0);
            customize(payload);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json").header("Authorization", "Bearer " + activeKey)
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            HttpResponse<String> response = readFullResponse(request);
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IllegalStateException(code() + " 工具规划返回 HTTP " + response.statusCode());
            JsonNode body = json.readTree(response.body());
            ModelCallContext.record(model, body.path("usage"));
            JsonNode message = body.path("choices").path(0).path("message");
            if (!message.isObject()) throw new IllegalStateException(code() + " 未返回工具规划结果");
            return json.convertValue(message, Map.class);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("工具规划已中断", error);
        } catch (IllegalArgumentException | IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("工具规划调用失败，请检查模型和网络"); }
    }

    /**
     * 扩展服务商专用请求字段；默认实现不修改请求。
     *
     * @param payload 待发送的请求字段映射
     */
    protected void customize(Map<String, Object> payload) {}

    /**
     * 组装系统消息和历史消息，并校验历史角色仅为 user 或 assistant。
     * 当前阶段允许图片且最后一条消息为用户消息时，将图片附加到该消息。
     *
     * @param system 系统提示词
     * @param messages 对话消息列表
     * @return 服务商接口需要的消息结构
     */
    private List<Map<String, Object>> requestMessages(String system, List<Map<String, String>> messages) {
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
    private void customizeThinking(Map<String, Object> payload) {
        Boolean enabled = ModelCallContext.thinkingOverride();
        if (enabled == null) return;
        if ("DEEPSEEK".equals(code())) payload.put("thinking", Map.of("type", enabled ? "enabled" : "disabled"));
        else if ("BAILIAN".equals(code())) payload.put("enable_thinking", enabled);
        else if (enabled) throw new IllegalArgumentException("当前模型暂不支持指定思考模式");
    }
}
