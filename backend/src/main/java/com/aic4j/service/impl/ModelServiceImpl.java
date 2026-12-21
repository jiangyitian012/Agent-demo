package com.aic4j.service.impl;

import com.aic4j.entity.ModelConfig;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.model.ModelAdapter;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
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
        requireTenantKey(provider, config);
        if (config == null) return adapter.chat(model, system, message);
        return adapter.chatWithKey(
                model, system, message, cipher.decrypt(config.keyCiphertext), Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    public String chatMessages(String provider, String model, String system, List<Map<String, String>> messages) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.chatMessagesWithKey(
                model, system, messages, key, Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    public String streamMessages(String provider, String model, String system, List<Map<String, String>> messages) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.streamMessagesWithKey(model, system, messages, key, Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    public Map<String, Object> toolStep(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.toolStepWithKey(model, messages, tools, key, Math.max(64, Math.min(8192, maxOutputTokens)));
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
                    Map.of("code", adapter.code(), "configured", stored || "DEMO".equals(adapter.code())
                            || (TenantContext.require() == 0 && adapter.configured())));
        }
        return result;
    }

    /** 租户只能使用自己配置的模型密钥，不能借用平台环境变量中的凭据。 */
    private void requireTenantKey(String provider, ModelConfig config) {
        if (TenantContext.require() != 0 && config == null && !"DEMO".equals(provider))
            throw new IllegalArgumentException("请先为当前租户配置模型密钥");
    }

    private ModelAdapter requireAdapter(String provider) {
        for (ModelAdapter adapter : adapters) {
            if (adapter.code().equals(provider)) return adapter;
        }
        throw new IllegalArgumentException("模型服务商不存在：" + provider);
    }
}
