package com.aic4j.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 阿里云百炼对话适配器，复用 OpenAI 兼容协议的消息、流式和工具调用实现。 */
@Component
public class BailianAdapter extends OpenAiCompatibleAdapter {
    /**
     * 使用应用中的默认百炼连接信息创建对话适配器。
     *
     * @param url 百炼兼容接口基础地址
     * @param key 默认接口密钥
     * @param json 处理请求和响应的 JSON 工具
     */
    public BailianAdapter(
            @Value("${app.models.bailian.url}") String url,
            @Value("${app.models.bailian.key}") String key,
            ObjectMapper json) {
        super(url, key, json);
    }

    /**
     * 返回本适配器的服务商编码。
     *
     * @return BAILIAN
     */
    public String code() {
        return "BAILIAN";
    }
}
