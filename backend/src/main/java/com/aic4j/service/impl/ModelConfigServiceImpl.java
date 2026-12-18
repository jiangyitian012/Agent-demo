package com.aic4j.service.impl;

import com.aic4j.entity.ModelConfig;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.ModelConfigService;
import com.aic4j.service.ModelService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 模型密钥加密入库，接口只返回配置状态。 */
@Service
public class ModelConfigServiceImpl implements ModelConfigService {
    private final ModelConfigMapper configs;
    private final AgentMapper agents;
    private final SecretCipher cipher;
    private final ModelService models;

    public ModelConfigServiceImpl(
            ModelConfigMapper configs,
            AgentMapper agents,
            SecretCipher cipher,
            ModelService models) {
        this.configs = configs;
        this.agents = agents;
        this.cipher = cipher;
        this.models = models;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ModelConfig item : configs.selectList(null)) result.add(view(item));
        return result;
    }

    /** 校验模型配置、加密 API Key，并通过 Mapper XML 检查重复项。 */
    @Transactional
    public Map<String, Object> save(Long id, Input input) {
        if (input == null) throw new IllegalArgumentException("模型配置不能为空");
        String name = required(input.name(), "配置名称", 120);
        String provider = required(input.provider(), "服务商", 30);
        String model = required(input.model(), "模型名称", 120);
        if (!List.of("DEEPSEEK", "GLM", "BAILIAN").contains(provider))
            throw new IllegalArgumentException("不支持该服务商");
        ModelConfig old = id == null ? null : require(id);
        ModelConfig duplicate = configs.findDuplicate(provider, model, id);
        if (duplicate != null) throw new IllegalArgumentException("该服务商和模型已存在配置");
        if (old != null
                && (!old.provider.equals(provider) || !old.model.equals(model))
                && usedByAgent(old)) throw new IllegalArgumentException("该模型正在被智能体使用，请先解除绑定");
        String key = input.apiKey() == null ? "" : input.apiKey().trim();
        if (key.length() > 4096) throw new IllegalArgumentException("API Key 过长");
        if (key.isBlank() && (old == null || !old.provider.equals(provider)))
            throw new IllegalArgumentException("请输入该服务商的 API Key");
        ModelConfig item = new ModelConfig();
        item.id = id;
        item.name = name;
        item.provider = provider;
        item.model = model;
        item.keyCiphertext = key.isBlank() ? old.keyCiphertext : cipher.encrypt(key);
        if (id == null) configs.insert(item);
        else configs.updateById(item);
        return view(item);
    }

    @Transactional
    public void delete(Long id) {
        ModelConfig item = require(id);
        if (usedByAgent(item)) throw new IllegalArgumentException("该模型正在被智能体使用，请先解除绑定");
        configs.deleteById(id);
    }

    public Map<String, Object> test(Long id) {
        ModelConfig item = require(id);
        String response =
                models.test(item.provider, item.model, cipher.decrypt(item.keyCiphertext));
        return Map.of(
                "connected",
                true,
                "provider",
                item.provider,
                "model",
                item.model,
                "reply",
                response);
    }

    /** 通过自定义 Mapper SQL 检查是否仍有智能体绑定该模型。 */
    private boolean usedByAgent(ModelConfig item) {
        return agents.countByProviderAndModel(item.provider, item.model) > 0;
    }

    private ModelConfig require(Long id) {
        ModelConfig item = configs.selectById(id);
        if (item == null) throw new IllegalArgumentException("模型配置不存在");
        return item;
    }

    private Map<String, Object> view(ModelConfig item) {
        return Map.of(
                "id",
                item.id,
                "name",
                item.name,
                "provider",
                item.provider,
                "model",
                item.model,
                "keyConfigured",
                true);
    }

    private String required(String value, String field, int limit) {
        if (value == null || value.isBlank() || value.trim().length() > limit)
            throw new IllegalArgumentException(field + "不能为空且不能超过 " + limit + " 字符");
        return value.trim();
    }
}
