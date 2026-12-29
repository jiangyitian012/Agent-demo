package com.aic4j.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 智谱 GLM 对话适配器，复用 OpenAI 兼容协议的消息、流式和工具调用实现。 */
@Component
public class GlmAdapter extends OpenAiCompatibleAdapter {
    /**
     * 使用应用中的默认智谱连接信息创建对话适配器。
     *
     * @param url 智谱兼容接口基础地址
     * @param key 默认接口密钥
     * @param json 处理请求和响应的 JSON 工具
     */
    public GlmAdapter(
            @Value("${app.models.glm.url}") String url,
            @Value("${app.models.glm.key}") String key,
            ObjectMapper json) {
        super(url, key, json);
    }

    /**
     * 返回本适配器的服务商编码。
     *
     * @return GLM
     */
    public String code() {
        return "GLM";
    }
}
