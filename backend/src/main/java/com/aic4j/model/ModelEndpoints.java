package com.aic4j.model;

import com.aic4j.entity.ModelRoute;
import java.net.URI;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 模型出站策略。默认仅认可当前厂商的官方主机和端口。
 * 自建网关、私有化部署及本地 Ollama 需要管理员单独配置精确的 host:port。
 * 保存和实际发起请求时都会重新验证，租户不能通过换地址携带旧密钥。
 */
@Component
public class ModelEndpoints {
    private final String allowed;
    private final String retrievalHosts;
    /** 原有三个直连适配器读取的是完整接口地址，旧库中尚未持久化路由。 */
    private final java.util.Map<String, String> legacyEndpoints;

    /**
     * 分开保管对话和检索的放行清单，并记录历史直连的实际发送地址。
     *
     * @param allowed 管理员放行的对话服务主机与端口
     * @param retrievalHosts 检索模型专用主机与端口
     * @param deepseekUrl 历史 DeepSeek 请求地址
     * @param glmUrl 历史 GLM 请求地址
     * @param bailianUrl 历史百炼请求地址
     */
    public ModelEndpoints(@Value("${app.security.allowed-model-hosts:}") String allowed,
            @Value("${app.security.allowed-retrieval-hosts:}") String retrievalHosts,
            @Value("${app.models.deepseek.url}") String deepseekUrl,
            @Value("${app.models.glm.url}") String glmUrl,
            @Value("${app.models.bailian.url}") String bailianUrl) {
        this.legacyEndpoints = java.util.Map.of("DEEPSEEK", deepseekUrl, "GLM", glmUrl, "BAILIAN", bailianUrl);
        this.allowed = allowed;
        this.retrievalHosts = retrievalHosts;
    }

    /**
     * 判断尚未生成路由记录的旧配置是否确实使用官方对话地址。
     * <p>
     * 部分环境通过环境变量把旧适配器指向私有网关，不能把网关凭据自动带到厂商。
     * 此处只返回判断结果，避免把可能包含查询参数的历史地址带到管理端。
     *
     * @param provider 对话服务商的公开目录项
     * @return 完整地址与官方配置精确一致时才允许复用
     */
    public boolean legacyUsesOfficial(ProviderCatalog.Provider provider) {
        String target = legacyEndpoints.get(provider.code());
        return target != null && target.equals(provider.chatEndpoint(provider.baseUrl(), provider.example()));
    }

    /**
     * 统一规范化地址，仅允许 HTTPS，显式放行的回环测试服务可使用 HTTP。
     * @param raw 原始地址
     * @param official 当前协议的默认地址，空字符串表示自建服务
     * @param retrieval 是否用于检索
     * @return 不带末尾斜杠的服务根路径
     */
    public String validate(String raw, String official, boolean retrieval) {
        if (raw == null || raw.isBlank() || raw.length() > 500) throw new IllegalArgumentException("请填写模型服务地址");
        URI uri;
        try { uri = URI.create(raw.trim()); }
        catch (Exception error) { throw new IllegalArgumentException("模型地址格式无效"); }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !uri.getRawPath().matches("[a-zA-Z0-9._/-]*") || uri.getRawPath().contains("..")
                || uri.getPort() == 0 || uri.getPort() > 65535)
            throw new IllegalArgumentException("模型地址不能包含账号、查询参数、片段或非法路径");
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        boolean local = "127.0.0.1".equals(host) || "localhost".equals(host) || "[::1]".equals(host);
        if (!https && !(local && "http".equalsIgnoreCase(uri.getScheme())))
            throw new IllegalArgumentException("模型地址必须使用 HTTPS，回环服务可使用 HTTP");
        int port = uri.getPort() < 0 ? (https ? 443 : 80) : uri.getPort();
        String target = host + ":" + port;
        boolean trusted = https && port == 443 && !local && !official.isBlank()
                && host.equalsIgnoreCase(URI.create(official).getHost());
        for (String value : (retrieval ? retrievalHosts : allowed).split(","))
            if (target.equalsIgnoreCase(value.trim())) trusted = true;
        if (!trusted) throw new IllegalArgumentException("服务地址未在平台允许的主机列表中，请联系管理员配置 " + target);
        return uri.toASCIIString().replaceAll("/+$", "");
    }

    /** 确保数据库中的路由仍符合平台当前策略，且不会将专用网关当成兼容协议。 */
    public void check(ProviderCatalog.Provider provider, ModelRoute route) {
        route.baseUrl = validate(route.baseUrl, provider.baseUrl(), false);
        if (!"DIRECT".equals(route.engine) && !"SPRING_AI".equals(route.engine))
            throw new IllegalArgumentException("模型调用引擎无效");
        if (provider.gateway() && !"DIRECT".equals(route.engine))
            throw new IllegalArgumentException("外部 AI 网关只能使用网关直连协议");
        if (route.timeoutSeconds == null || route.timeoutSeconds < 5 || route.timeoutSeconds > 180)
            throw new IllegalArgumentException("请求时限需在 5 到 180 秒之间");
    }
}
