package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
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
        String activeKey = apiKey == null || apiKey.isBlank() ? key : apiKey;
        if (activeKey == null || activeKey.isBlank())
            throw new IllegalStateException(code() + " 未配置 API Key，请在模型配置中填写");
        try {
            Map<String, Object> payload = new LinkedHashMap<String, Object>();
            payload.put("model", model);
            payload.put("stream", false);
            payload.put("max_tokens", maxTokens);
            payload.put(
                    "messages",
                    List.of(
                            Map.of("role", "system", "content", system),
                            Map.of("role", "user", "content", message)));
            customize(payload);
            String body = json.writeValueAsString(payload);
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(120))
                            .header("Content-Type", "application/json")
                            .header("Authorization", "Bearer " + activeKey)
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build();
            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(
                        code() + " 返回 HTTP " + response.statusCode() + "，请检查模型、密钥、余额和权限");
            }
            JsonNode responseJson = json.readTree(response.body());
            JsonNode choice = responseJson.path("choices").path(0);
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

    /** 子类只添加厂商明确支持的请求字段。 */
    protected void customize(Map<String, Object> payload) {}
}
