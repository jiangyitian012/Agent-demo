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

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param configs 对话模型配置表，保存服务商、模型标识和加密后的密钥对应的数据访问接口。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param cipher 加密和解密受保护配置或任务载荷的组件。
     * @param models 统一调用对话模型的服务。
     */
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

    /**
     * 查询当前组件管理的数据列表。
     * @return 返回符合当前查询条件的记录列表。
     */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ModelConfig item : configs.selectList(null)) result.add(view(item));
        return result;
    }

    /** 校验模型配置、加密 API Key，并通过 Mapper XML 检查重复项。
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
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

    /**
     * 删除或清理模型配置服务Impl操作。
     * @param id 记录标识。
     */
    @Transactional
    public void delete(Long id) {
        ModelConfig item = require(id);
        if (usedByAgent(item)) throw new IllegalArgumentException("该模型正在被智能体使用，请先解除绑定");
        configs.deleteById(id);
    }

    /**
     * 运行当前对象的验证逻辑并返回结果。
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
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

    /** 通过自定义 Mapper SQL 检查是否仍有智能体绑定该模型。
     * @param item 检索结果项。
     * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
     */
    private boolean usedByAgent(ModelConfig item) {
        return agents.countByProviderAndModel(item.provider, item.model) > 0;
    }

    /**
     * 校验模型配置服务Impl操作并确认是否满足约束。
     * @param id 记录标识。
     * @return 返回本次处理得到的模型配置服务Impl操作对象或结果。
     */
    private ModelConfig require(Long id) {
        ModelConfig item = configs.selectById(id);
        if (item == null) throw new IllegalArgumentException("模型配置不存在");
        return item;
    }

    /**
     * 处理视图相关数据，并返回处理结果。
     * @param item 检索结果项。
     * @return 返回本次操作生成的结果字段映射。
     */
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

    /**
     * 判断模型配置服务Impl操作是否满足当前处理条件。
     * @param value 映射值。
     * @param field 对象字段。
     * @param limit 处理数量上限。
     * @return 返回处理后的模型配置服务Impl操作文本或标识。
     */
    private String required(String value, String field, int limit) {
        if (value == null || value.isBlank() || value.trim().length() > limit)
            throw new IllegalArgumentException(field + "不能为空且不能超过 " + limit + " 字符");
        return value.trim();
    }
}
