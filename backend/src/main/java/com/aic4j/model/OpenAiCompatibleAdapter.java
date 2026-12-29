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

/** 三家服务均可使用各自的 OpenAI 兼容聊天接口。 */
public abstract class OpenAiCompatibleAdapter implements ModelAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenAiCompatibleAdapter.class);
    private final String url;
    private final String key;
    private final ObjectMapper json;
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    protected OpenAiCompatibleAdapter(String url, String key, ObjectMapper json) {
        this.url = url;
        this.key = key;
        this.json = json;
    }

    public boolean configured() {
        return key != null && !key.isBlank();
    }

    public String chat(String model, String system, String message) {
        return chatWithKey(model, system, message, null, 2048);
    }

    public String chatWithKey(
            String model, String system, String message, String apiKey, int maxTokens) {
        return chatMessagesWithKey(model, system, List.of(Map.of("role", "user", "content", message)), apiKey, maxTokens);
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

    /** 逐条读取上游 SSE；网络错误不会将半截文本伪装为完整回复。 */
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

    /** 非流式工具规划；最终回答仍由独立的真实流式请求生成。 */
    public Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        String activeKey = apiKey == null || apiKey.isBlank() ? key : apiKey;
        if (activeKey == null || activeKey.isBlank()) throw new IllegalStateException(code() + " 未配置 API Key");
        try {
            Map<String, Object> payload = new LinkedHashMap<String, Object>();
            payload.put("model", model); payload.put("stream", false); payload.put("max_tokens", maxTokens);
            payload.put("messages", messages); payload.put("tools", tools); payload.put("tool_choice", "auto");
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

    /** 子类只添加厂商明确支持的请求字段。 */
    protected void customize(Map<String, Object> payload) {}

    /** 图像仅随最终生成和证据校对发送，不参与结构化 NLU。 */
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

    /** 最终回答的思考开关按厂商协议转换，不影响结构化 NLU。 */
    private void customizeThinking(Map<String, Object> payload) {
        Boolean enabled = ModelCallContext.thinkingOverride();
        if (enabled == null) return;
        if ("DEEPSEEK".equals(code())) payload.put("thinking", Map.of("type", enabled ? "enabled" : "disabled"));
        else if ("BAILIAN".equals(code())) payload.put("enable_thinking", enabled);
        else if (enabled) throw new IllegalArgumentException("当前模型暂不支持指定思考模式");
    }
}
