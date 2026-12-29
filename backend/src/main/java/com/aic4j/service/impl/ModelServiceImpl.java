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

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param adapters adapters数据列表。
     * @param configs 对话模型配置表，保存服务商、模型标识和加密后的密钥对应的数据访问接口。
     * @param cipher 加密和解密受保护配置或任务载荷的组件。
     */
    public ModelServiceImpl(
            List<ModelAdapter> adapters, ModelConfigMapper configs, SecretCipher cipher) {
        this.adapters = adapters;
        this.configs = configs;
        this.cipher = cipher;
    }

    /**
     * 处理一次对话请求并返回对话结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param message 当前用户输入。
     * @return 返回处理后的模型调用服务实现类操作文本或标识。
     */
    public String chat(String provider, String model, String system, String message) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        com.aic4j.model.ModelCallContext.markRequest(provider);
        if (config == null) return adapter.chat(model, system, message);
        return adapter.chatWithKey(
                model, system, message, cipher.decrypt(config.keyCiphertext), Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    /**
     * 执行消息处理并返回相应结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param messages 对话消息列表。
     * @return 返回处理后的消息文本或标识。
     */
    public String chatMessages(String provider, String model, String system, List<Map<String, String>> messages) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        com.aic4j.model.ModelCallContext.markRequest(provider);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.chatMessagesWithKey(
                model, system, messages, key, Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    /**
     * 处理流消息相关数据，并返回处理结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param messages 对话消息列表。
     * @return 返回处理后的流消息文本或标识。
     */
    public String streamMessages(String provider, String model, String system, List<Map<String, String>> messages) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        com.aic4j.model.ModelCallContext.markRequest(provider);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.streamMessagesWithKey(model, system, messages, key, Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    /**
     * 处理工具步骤相关数据，并返回处理结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param messages 对话消息列表。
     * @param tools 提供给模型或执行器的工具定义列表。
     * @return 返回本次操作生成的结果字段映射。
     */
    public Map<String, Object> toolStep(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        com.aic4j.model.ModelCallContext.markRequest(provider);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.toolStepWithKey(model, messages, tools, key, Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    /**
     * 处理工具计划相关数据，并返回处理结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param messages 对话消息列表。
     * @param tools 提供给模型或执行器的工具定义列表。
     * @return 返回本次操作生成的结果字段映射。
     */
    public Map<String, Object> toolPlan(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools) {
        ModelAdapter adapter = requireAdapter(provider);
        ModelConfig config = configs.findByProviderAndModel(provider, model);
        requireTenantKey(provider, config);
        com.aic4j.model.ModelCallContext.markRequest(provider);
        String key = config == null ? null : cipher.decrypt(config.keyCiphertext);
        return adapter.toolPlanWithKey(model, messages, tools, key, Math.max(64, Math.min(8192, maxOutputTokens)));
    }

    /**
     * 运行当前对象的验证逻辑并返回结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param apiKey 接口键文本值。
     * @return 返回处理后的测试文本或标识。
     */
    public String test(String provider, String model, String apiKey) {
        return requireAdapter(provider).chatWithKey(model, "请用简短文字回答。", "请回复 OK。", apiKey, 64);
    }

    /**
     * 查询厂商列表。
     * @return 返回符合当前查询条件的记录列表。
     */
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

    /** 租户只能使用自己配置的模型密钥，不能借用平台环境变量中的凭据。
     * @param provider 模型服务商。
     * @param config 智能体配置。
     */
    private void requireTenantKey(String provider, ModelConfig config) {
        if (TenantContext.require() != 0 && config == null && !"DEMO".equals(provider))
            throw new IllegalArgumentException("请先为当前租户配置模型密钥");
    }

    /**
     * 校验适配器并确认是否满足约束。
     * @param provider 模型服务商。
     * @return 返回本次处理得到的适配器对象或结果。
     */
    private ModelAdapter requireAdapter(String provider) {
        for (ModelAdapter adapter : adapters) {
            if (adapter.code().equals(provider)) return adapter;
        }
        throw new IllegalArgumentException("模型服务商不存在：" + provider);
    }
}
