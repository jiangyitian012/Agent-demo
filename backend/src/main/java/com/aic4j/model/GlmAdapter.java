package com.aic4j.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 智谱 GLM 适配器。 */
@Component
public class GlmAdapter extends OpenAiCompatibleAdapter {
    public GlmAdapter(
            @Value("${app.models.glm.url}") String url,
            @Value("${app.models.glm.key}") String key,
            ObjectMapper json) {
        super(url, key, json);
    }

    public String code() {
        return "GLM";
    }
}
