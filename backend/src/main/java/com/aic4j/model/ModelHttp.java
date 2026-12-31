package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 直连模型和检索模型共享连接池。只接收已通过平台地址校验的目标。
 * 禁止重定向和自动重试，限制单次请求总时长及回包大小，防止上游拖住工作线程。
 */
public final class ModelHttp {
    /** 两种调用引擎共用响应上限，避免切换引擎绕过资源保护。 */
    static final int MAX_INPUT_BYTES = 48 * 1024 * 1024;
    static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(Duration.ofSeconds(10)).build();

    /** 共享 HTTP 连接和响应上限，调用者通过静态方法提交已核验的请求。 */
    private ModelHttp() {}

    /** 构造限时请求。无密钥的本地服务不发送伪造的 Authorization 头。 */
    static Response open(ObjectMapper json, String url, String key, Object body, int seconds,
            Map<String, String> headers) throws IOException {
        Request.Builder request = new Request.Builder().url(url);
        if (key != null && !key.isBlank()) request.header("Authorization", "Bearer " + key);
        for (Map.Entry<String, String> header : headers.entrySet()) request.header(header.getKey(), header.getValue());
        byte[] bytes = json.writeValueAsBytes(body);
        if (bytes.length > MAX_INPUT_BYTES) throw new IllegalArgumentException("模型输入超过大小限制");
        OkHttpClient client = CLIENT.newBuilder().readTimeout(Duration.ofSeconds(seconds))
                .callTimeout(Duration.ofSeconds(seconds)).build();
        Response response = client.newCall(request.post(RequestBody.create(bytes,
                MediaType.get("application/json; charset=utf-8"))).build()).execute();
        if (!response.isSuccessful() || response.body() == null) {
            response.close();
            throw ModelUnavailableException.status(response.code());
        }
        return response;
    }

    /** 同时限制声明大小和真实读取量，拒绝空响应及携带厂商错误的成功状态码。 */
    static JsonNode post(ObjectMapper json, String url, String key, Object body, int seconds,
            Map<String, String> headers) {
        try (Response response = open(json, url, key, body, seconds, headers)) {
            byte[] bytes = response.body().byteStream().readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IllegalStateException("模型响应超过 8 MB");
            JsonNode result = json.readTree(new String(bytes, StandardCharsets.UTF_8));
            if (result == null || !result.isObject() || result.hasNonNull("error"))
                throw new IllegalStateException("上游未返回有效的模型响应");
            return result;
        } catch (IOException error) {
            throw ModelUnavailableException.classify(error, "模型调用超时、连接中断或响应无法解析");
        }
    }

    /**
     * 复用受限 HTTP 客户端访问已核准的向量服务。禁用自动重试和跳转，整个调用限时 30 秒。
     * <p>
     * 只返回成功响应里的 data，不透传第三方的错误内容。code 必须是数字零，
     * 防止类型转换把布尔值或小数当作成功。读取响应时仍受 8 MiB 的解压后上限约束。
     *
     * @param json 统一序列化器
     * @param url 经过本租户向量服务白名单核验的请求地址
     * @param token 当前请求的向量服务凭据，不写日志和检查点
     * @param body 向量库请求对象
     * @return 向量服务的结果节点
     */
    public static JsonNode vectorData(ObjectMapper json, String url, String token, Object body) {
        JsonNode result;
        try {
            result = post(json, url, token, body, 30, Map.of());
        } catch (IllegalStateException error) {
            throw new IllegalStateException("Milvus 请求失败，请检查服务可用性、响应大小和连接配置", error);
        }
        JsonNode code = result.path("code");
        if (!code.isIntegralNumber() || !code.canConvertToInt())
            throw new IllegalStateException("Milvus 返回了无效的状态码");
        if (code.intValue() != 0) throw new IllegalStateException("Milvus 操作失败，错误码 " + code.intValue());
        return result.path("data");
    }
}
