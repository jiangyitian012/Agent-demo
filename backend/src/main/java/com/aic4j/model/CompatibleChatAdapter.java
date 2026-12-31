package com.aic4j.model;

import com.aic4j.entity.ModelRoute;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

/** 按当前租户的配置创建直连适配器，无静态密钥，不跨租户复用模型对象。 */
public final class CompatibleChatAdapter extends OpenAiCompatibleAdapter {
    private final ProviderCatalog.Provider provider;

    /** 使用统一的路径拼接规则，保证连接测试与运行时访问相同的地址。 */
    public CompatibleChatAdapter(ProviderCatalog.Provider provider, ModelRoute route, String model, ObjectMapper json) {
        super(provider.chatEndpoint(route.baseUrl, model), "", json, route.timeoutSeconds, provider.keyRequired());
        this.provider = provider;
    }

    /**
     * 使用目录中已核验的厂商标识，让不同兼容厂商的统计和权限仍相互独立。
     * @return 当前适配器对应的服务商编码，不含模型名称或认证信息
     */
    public String code() { return provider.code(); }

    /** 规划阶段默认禁用额外思考，最终回答仍尊重智能体的请求选项。 */
    protected void customize(Map<String, Object> payload) {
        if ("DEEPSEEK".equals(code()) || "GLM".equals(code()))
            payload.put("thinking", Map.of("type", "disabled"));
    }
}
