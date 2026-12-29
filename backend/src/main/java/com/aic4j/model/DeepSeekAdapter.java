package com.aic4j.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DeepSeek 对话模型适配器，复用 OpenAI 兼容协议的请求与响应处理。
 * 本类提供服务商编码，并为请求加入关闭深度思考的配置。
 */
@Component
public class DeepSeekAdapter extends OpenAiCompatibleAdapter {
    /**
     * 使用应用配置的默认连接信息创建 DeepSeek 适配器。
     *
     * @param url DeepSeek 接口基础地址
     * @param key 默认模型接口密钥
     * @param json 处理兼容协议 JSON 请求与响应的工具
     */
    public DeepSeekAdapter(
            @Value("${app.models.deepseek.url}") String url,
            @Value("${app.models.deepseek.key}") String key,
            ObjectMapper json) {
        super(url, key, json);
    }

    /**
     * 标识该适配器支持的模型服务商。
     *
     * @return DEEPSEEK 服务商编码
     */
    public String code() {
        return "DEEPSEEK";
    }

    /**
     * 为对话请求设置 thinking.type=disabled，关闭深度思考模式。
     *
     * @param payload 将发送给模型接口的请求字段映射
     */
    protected void customize(Map<String, Object> payload) {
        // 关闭深度思考，便于短连接测试和结构化 NLU 输出。
        payload.put("thinking", Map.of("type", "disabled"));
    }
}
