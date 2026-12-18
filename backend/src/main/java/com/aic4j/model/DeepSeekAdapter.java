package com.aic4j.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** DeepSeek 适配器。 */
@Component
public class DeepSeekAdapter extends OpenAiCompatibleAdapter {
    public DeepSeekAdapter(
            @Value("${app.models.deepseek.url}") String url,
            @Value("${app.models.deepseek.key}") String key,
            ObjectMapper json) {
        super(url, key, json);
    }

    public String code() {
        return "DEEPSEEK";
    }

    protected void customize(Map<String, Object> payload) {
        // 关闭深度思考，便于短连接测试和结构化 NLU 输出。
        payload.put("thinking", Map.of("type", "disabled"));
    }
}
