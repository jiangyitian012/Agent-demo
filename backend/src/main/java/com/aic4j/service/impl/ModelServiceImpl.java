package com.aic4j.service.impl;

import com.aic4j.entity.ModelConfig;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.model.ModelAdapter;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.ModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 将统一模型请求分派到具体适配器。 */
@Service
public class ModelServiceImpl implements ModelService {
    private final List<ModelAdapter> adapters;
    private final ModelConfigMapper configs;
    private final SecretCipher cipher;
    @Value("${app.models.max-output-tokens:2048}")
    private int maxOutputTokens = 2048;

    public ModelServiceImpl(
            List<ModelAdapter> adapters, ModelConfigMapper configs, SecretCipher cipher) {
        this.adapters = adapters;
        this.configs = configs;
        this.cipher = cipher;
    }

    public String chat(String provider, String model, String system, String message) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        if (config == null) return adapter.chat(model, system, message);
        return adapter.chatWithKey(
                model, system, message, cipher.decrypt(config.keyCiphertext), Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    public String test(String provider, String model, String apiKey) {
        return requireAdapter(provider).chatWithKey(model, "请用简短文字回答。", "请回复 OK。", apiKey, 64);
    }

    public List<Map<String, Object>> providers() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ModelAdapter adapter : adapters) {
            boolean stored =
                    configs.selectCount(
                                    new QueryWrapper<ModelConfig>().eq("provider", adapter.code()))
                            > 0;
            result.add(
                    Map.of("code", adapter.code(), "configured", adapter.configured() || stored));
        }
        return result;
    }

    private ModelAdapter requireAdapter(String provider) {
        for (ModelAdapter adapter : adapters) {
            if (adapter.code().equals(provider)) return adapter;
        }
        throw new IllegalArgumentException("模型服务商不存在：" + provider);
    }
}
