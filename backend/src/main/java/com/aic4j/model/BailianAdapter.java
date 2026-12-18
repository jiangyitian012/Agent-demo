package com.aic4j.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 阿里云百炼适配器。 */
@Component
public class BailianAdapter extends OpenAiCompatibleAdapter {
    public BailianAdapter(
            @Value("${app.models.bailian.url}") String url,
            @Value("${app.models.bailian.key}") String key,
            ObjectMapper json) {
        super(url, key, json);
    }

    public String code() {
        return "BAILIAN";
    }
}
