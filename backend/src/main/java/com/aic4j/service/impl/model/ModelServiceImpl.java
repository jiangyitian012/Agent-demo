package com.aic4j.service.impl.model;

import com.aic4j.service.impl.conversation.TurnReceipts;
import com.aic4j.service.impl.outbound.OutboundLimits;

import com.aic4j.entity.ModelConfig;
import com.aic4j.entity.ModelRoute;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.model.CompatibleChatAdapter;
import com.aic4j.model.GatewayAdapter;
import com.aic4j.model.ModelAdapter;
import com.aic4j.model.ModelCallContext;
import com.aic4j.model.ModelEndpoints;
import com.aic4j.model.ProviderCatalog;
import com.aic4j.model.SpringChatAdapter;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 统一管理对话、流式生成和工具规划使用的模型。
 * <p>
 * 每次调用均按可信租户重新读取模型和路由，凭据仅存在于本次请求对象。
 * 两种引擎返回相同的消息格式，工具执行统一由图中的确认与执行节点控制。
 */
@Service
public class ModelServiceImpl implements ModelService {
    private final List<ModelAdapter> adapters;
    private final ModelConfigMapper configs;
    private final TurnReceipts receipts;
    private final SecretCipher cipher;
    private final ObjectMapper json;
    private final ModelEndpoints endpoints;
    private final OutboundLimits limits;
    private final ModelHealth health;
    private final int maxTokens;

    /** 注入已有厂商适配器和租户路由，输出预算同时适用于直连与 Spring AI。 */
    public ModelServiceImpl(List<ModelAdapter> adapters, ModelConfigMapper configs, TurnReceipts receipts,
            SecretCipher cipher, ObjectMapper json, ModelEndpoints endpoints, OutboundLimits limits, ModelHealth health,
            @Value("${app.models.max-output-tokens:2048}") int maxOutputTokens) {
        this.adapters = adapters;
        this.configs = configs;
        this.receipts = receipts;
        this.cipher = cipher;
        this.json = json;
        this.endpoints = endpoints;
        this.limits = limits;
        this.health = health;
        this.maxTokens = Math.max(64, Math.min(8192, maxOutputTokens));
    }

    /** 仅在当前线程传递适配器与凭据，禁止将明文凭据写入日志。 */
    private record Selection(ModelAdapter adapter, String key, long id, String version) {
        @Override public String toString() { return adapter.code(); }
    }

    /**
     * 装配一次调用所需的适配器。
     * @param provider 数据库中的服务商编码
     * @param model 模型标识，包含自建服务部署名
     * @param tools 是否申请原生工具调用能力
     * @return 已校验的本次调用上下文
     */
    private Selection resolve(String provider, String model, boolean tools) {
        long tenant = TenantContext.require();
        if ("DEMO".equals(provider)) return new Selection(legacy(provider), null, 0, "");
        ProviderCatalog.Provider vendor = ProviderCatalog.require(provider);
        ModelConfig item = configs.findByProviderAndModel(vendor.code(), model);
        if (item == null) {
            // 兼容历史系统级调用，租户绝不回退到其他租户或平台的密钥。
            if (tenant == 0) return new Selection(legacy(provider), null, 0, "");
            throw new IllegalArgumentException("当前租户尚未配置该模型");
        }
        // 数据库的排序规则可能忽略大小写。只有精确匹配的模型才可以使用已登记的凭据。
        if (!vendor.code().equals(item.provider) || !model.equals(item.model))
            throw new IllegalArgumentException("模型名称与登记的配置不一致");
        String current = receipts.modelVersion(item);
        String version = ModelCallContext.modelVersion();
        if (!version.isBlank() && !version.equals(current))
            throw new com.aic4j.service.MemoryConflictException("本轮模型配置已发生变化，请核对后重新发起");
        ModelRoute route = item.route;
        if (route != null && !Boolean.TRUE.equals(route.enabled)) throw new IllegalArgumentException("该模型已停用");
        if (tools && route != null && !Boolean.TRUE.equals(route.toolsEnabled))
            throw new IllegalArgumentException("当前模型关闭了函数调用，请选择支持工具的模型");
        String key = item.keyCiphertext == null || item.keyCiphertext.isBlank() ? "" : cipher.decrypt(item.keyCiphertext);
        if (vendor.keyRequired() && key.isBlank()) throw new IllegalArgumentException("请先在模型配置中填写该模型的 API Key");
        ModelAdapter adapter;
        if (route == null) adapter = legacy(provider);
        else {
            endpoints.check(vendor, route);
            if (vendor.gateway()) adapter = new GatewayAdapter(route, json);
            else if ("SPRING_AI".equals(route.engine)) adapter = new SpringChatAdapter(vendor, route, json);
            else adapter = new CompatibleChatAdapter(vendor, route, model, json);
        }
        return new Selection(adapter, key, item.id, current);
    }

    /** 未设置扩展路由的旧配置保留原有厂商环境变量和默认地址。 */
    private ModelAdapter legacy(String provider) {
        for (ModelAdapter adapter : adapters) if (adapter.code().equals(provider)) return adapter;
        throw new IllegalArgumentException("该模型缺少调用策略，请重新保存配置");
    }

    /** 调用入口只负责描述模型动作，权限、出站预算和保护状态统一核验。 */
    private interface Call<T> {
        T send(ModelAdapter adapter, String key);
    }

    /**
     * 只有配置与凭据有效、并发预算充足并通过故障保护后才开始实际调用。
     * @param provider 已绑定服务商编码
     * @param model 精确的模型标识
     * @param tools 是否要求模型支持原生函数调用
     * @param test 是否由管理员主动进行连接测试
     * @param call 本次模型操作
     * @return 正常回复或待图流程复核的函数候选
     */
    private <T> T execute(String provider, String model, boolean tools, boolean test, Call<T> call) {
        try (OutboundLimits.Permit permit = limits.acquire()) {
            Selection target = resolve(provider, model, tools);
            ModelHealth.Attempt attempt = health.begin(target.id(), target.version(), test);
            Throwable failure = null;
            try {
                ModelCallContext.markRequest(target.adapter().code());
                return call.send(target.adapter(), target.key());
            } catch (RuntimeException | Error error) {
                failure = error;
                throw error;
            } finally {
                health.finish(attempt, failure);
            }
        }
    }

    /**
     * 读取当前租户的实际配置，不允许通过问答参数覆盖服务地址或使用别的智能体的模型。
     * <p>
     * 先校验身份范围和目标，再进行检索。检索期间发生的密钥或路由变化由 resolve 再次核对。
     * @param id 当前租户内的模型 ID
     * @param target 浏览器选中模型时取得的公开指纹
     * @return 包含内部调用版本的模型选择结果
     */
    public QuestionModel questionModel(long id, String target) {
        if (id == 0 && "DEMO".equals(target)) return new QuestionModel("DEMO", "demo", "");
        if (id <= 0) throw new IllegalArgumentException("请选择知识问答使用的对话模型");
        ModelConfig selected = configs.findWithRoute(id);
        if (selected == null || !ModelConfigServiceImpl.target(selected).equals(target))
            throw new com.aic4j.service.MemoryConflictException("模型不存在或调用目标已更改，请刷新列表后重新选择");
        ProviderCatalog.Provider vendor = ProviderCatalog.require(selected.provider);
        if (selected.route != null) {
            if (!Boolean.TRUE.equals(selected.route.enabled)) throw new IllegalArgumentException("所选模型已停用");
            endpoints.check(vendor, selected.route);
        }
        if (vendor.keyRequired() && (selected.keyCiphertext == null || selected.keyCiphertext.isBlank()))
            throw new IllegalArgumentException("所选模型尚未配置密钥");
        return new QuestionModel(selected.provider, selected.model, receipts.modelVersion(selected));
    }

    /** 原始单条消息与短期会话消息共用同一套权限和并发控制。 */
    public String chat(String provider, String model, String system, String message) {
        return execute(provider, model, false, false, new Call<String>() {
            public String send(ModelAdapter adapter, String key) {
                return adapter.chatWithKey(model, system, message, key, maxTokens);
            }
        });
    }

    /** 历史消息保留用户和助手角色，不拼接到系统提示词。 */
    public String chatMessages(String provider, String model, String system, List<Map<String, String>> messages) {
        return execute(provider, model, false, false, new Call<String>() {
            public String send(ModelAdapter adapter, String key) {
                return adapter.chatMessagesWithKey(model, system, messages, key, maxTokens);
            }
        });
    }

    /** 流式输出完成或异常中断后才归还并发许可。 */
    public String streamMessages(String provider, String model, String system, List<Map<String, String>> messages) {
        return execute(provider, model, false, false, new Call<String>() {
            public String send(ModelAdapter adapter, String key) {
                return adapter.streamMessagesWithKey(model, system, messages, key, maxTokens);
            }
        });
    }

    /** 只让模型选择工具及参数，实际调用前必须再次核对挂载和授权。 */
    public Map<String, Object> toolStep(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools) {
        return execute(provider, model, true, false, new Call<Map<String, Object>>() {
            public Map<String, Object> send(ModelAdapter adapter, String key) {
                return adapter.toolStepWithKey(model, messages, tools, key, maxTokens);
            }
        });
    }

    /** 图的语义规划仅接收结构化建议，模型不能通过规划函数执行外部操作。 */
    public Map<String, Object> toolPlan(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools) {
        return execute(provider, model, true, false, new Call<Map<String, Object>>() {
            public Map<String, Object> send(ModelAdapter adapter, String key) {
                return adapter.toolPlanWithKey(model, messages, tools, key, maxTokens);
            }
        });
    }

    /** 测试会实际调用已保存模型，不接受浏览器另传密钥或地址。 */
    public String test(String provider, String model) {
        return execute(provider, model, false, true, new Call<String>() {
            public String send(ModelAdapter adapter, String key) {
                return adapter.chatWithKey(model, "请用简短文字回答。", "请回复 OK。", key, 64);
            }
        });
    }

    /** 通过同一目录向控制台提供默认地址、引擎、凭据要求及当前租户保存状态。 */
    public List<Map<String, Object>> providers() {
        Set<String> saved = new HashSet<String>();
        for (ModelConfig row : configs.listWithRoutes()) {
            if (row.route != null && !Boolean.TRUE.equals(row.route.enabled)) continue;
            if (!ProviderCatalog.require(row.provider).keyRequired() || row.keyCiphertext != null && !row.keyCiphertext.isBlank())
                saved.add(row.provider);
        }
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        result.add(Map.of("code", "DEMO", "name", "本地演示", "configured", true));
        for (ProviderCatalog.Provider vendor : ProviderCatalog.all()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("code", vendor.code());
            row.put("name", vendor.name());
            row.put("baseUrl", vendor.baseUrl());
            row.put("example", vendor.example());
            row.put("embeddingUrl", vendor.retrievalBase("EMBEDDING"));
            row.put("rerankUrl", vendor.retrievalBase("RERANK"));
            row.put("keyRequired", vendor.keyRequired());
            row.put("configured", saved.contains(vendor.code()));
            row.put("engine", vendor.defaultEngine());
            row.put("engines", vendor.gateway() ? List.of("DIRECT") : List.of("DIRECT", "SPRING_AI"));
            result.add(row);
        }
        return result;
    }
}
