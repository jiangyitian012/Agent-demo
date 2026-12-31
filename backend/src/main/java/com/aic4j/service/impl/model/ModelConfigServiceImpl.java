package com.aic4j.service.impl.model;

import com.aic4j.service.impl.conversation.TurnReceipts;
import com.aic4j.service.impl.tool.ToolOperationLedger;

import com.aic4j.entity.ModelConfig;
import com.aic4j.entity.ModelRoute;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.mapper.ModelRouteMapper;
import com.aic4j.model.ModelEndpoints;
import com.aic4j.model.ProviderCatalog;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.ModelConfigService;
import com.aic4j.service.ModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理租户自己的对话模型。模型、密钥与调用策略在同一事务内保存。
 * <p>
 * 老模型没有策略行时仍按原适配器运行。新模型允许先保存为待配置状态，
 * 运行时必须具备对应厂商要求的凭据且未停用。
 */
@Service
public class ModelConfigServiceImpl implements ModelConfigService {
    private final ModelConfigMapper configs;
    private final ModelRouteMapper routes;
    private final AgentMapper agents;
    private final SecretCipher cipher;
    private final ModelService models;
    private final ModelEndpoints endpoints;
    private final ModelHealth health;
    private final TurnReceipts receipts;

    /** 注入租户隔离的数据访问组件、密钥保护及实际调用入口。 */
    public ModelConfigServiceImpl(ModelConfigMapper configs, ModelRouteMapper routes, AgentMapper agents,
            SecretCipher cipher, ModelService models, ModelEndpoints endpoints, ModelHealth health, TurnReceipts receipts) {
        this.health = health;
        this.receipts = receipts;
        this.configs = configs;
        this.routes = routes;
        this.agents = agents;
        this.cipher = cipher;
        this.models = models;
        this.endpoints = endpoints;
    }

    /**
     * 校验新挂载的模型。只查本租户，并与修改、删除配置使用相同的行锁。
     * <p>
     * MySQL 的排序规则可能忽略大小写或尾部空格，额外精确比较避免实际调用未登记的部署名。
     * 这里只检查配置完整性，网络连通性由用户主动测试，以免保存时产生意外费用。
     */
    @Transactional
    public void requireReady(String provider, String model) {
        ModelConfig item = configs.selectOne(new QueryWrapper<ModelConfig>()
                .eq("provider", provider).eq("model", model).last("FOR UPDATE"));
        if (item == null || !provider.equals(item.provider) || !model.equals(item.model))
            throw new IllegalArgumentException("请先在当前租户配置并选择相同的对话模型");
        ProviderCatalog.Provider vendor = ProviderCatalog.require(provider);
        ModelRoute route = routes.selectById(item.id);
        if (route != null) {
            if (!Boolean.TRUE.equals(route.enabled)) throw new IllegalArgumentException("模型已停用，请选择其他模型");
            endpoints.check(vendor, route);
        }
        if (vendor.keyRequired() && (item.keyCiphertext == null || item.keyCiphertext.isBlank()))
            throw new IllegalArgumentException("模型仍在等待密钥，请先完成配置");
    }

    /** 一次读取本租户的扩展策略，列表不查询其他租户也不返回密文。 */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ModelConfig item : configs.listWithRoutes()) result.add(view(item, item.route));
        return result;
    }

    /**
     * 保存配置时锁住原行，避免并发编辑导致新地址意外复用旧密钥。
     * @param id 为空时创建，非空时必须为当前租户的模型
     * @param input 厂商、模型名、地址、引擎和可选凭据
     * @return 脱敏后的新配置
     */
    @Transactional
    public Map<String, Object> save(Long id, Input input) {
        if (input == null) throw new IllegalArgumentException("模型配置不能为空");
        ProviderCatalog.Provider provider = ProviderCatalog.require(input.provider());
        String model = required(input.model(), "模型名称");
        ModelConfig old = id == null ? null : require(id, true);
        if (configs.findDuplicate(provider.code(), model, id) != null)
            throw new IllegalArgumentException("该服务商和模型已存在配置");
        boolean same = old != null && old.provider.equals(provider.code());
        if (old != null && (!same || !old.model.equals(model)) && usedByAgent(old))
            throw new IllegalArgumentException("该模型正在被智能体使用，请先解除绑定");

        ModelRoute previous = id == null ? null : routes.selectById(id);
        ModelRoute prior = same && previous != null ? previous : defaults(provider);
        ModelRoute route = new ModelRoute();
        route.engine = input.engine() == null ? prior.engine : input.engine();
        route.baseUrl = input.baseUrl() == null ? prior.baseUrl : input.baseUrl().trim();
        route.enabled = input.enabled() == null ? prior.enabled : input.enabled();
        route.toolsEnabled = input.toolsEnabled() == null ? prior.toolsEnabled : input.toolsEnabled();
        route.timeoutSeconds = input.timeoutSeconds() == null ? prior.timeoutSeconds : input.timeoutSeconds();
        route.updatedAt = LocalDateTime.now();
        endpoints.check(provider, route);

        String key = input.apiKey() == null ? "" : input.apiKey().trim();
        if (key.length() > 4096 || (!key.isEmpty() && !key.matches("[!-~]+")))
            throw new IllegalArgumentException("API Key 格式无效");
        boolean clear = Boolean.TRUE.equals(input.clearKey());
        if (clear && !key.isEmpty()) throw new IllegalArgumentException("不能同时清除和填写密钥");
        // 迁移旧配置时比对实际直连地址，避免把私有代理的凭据自动转给厂商。
        boolean sameTarget = same && route.baseUrl.equals(prior.baseUrl)
                && (previous != null || endpoints.legacyUsesOfficial(provider));
        boolean preserve = sameTarget && !clear && key.isEmpty();
        if (!preserve && key.isEmpty() && !clear && old != null && !old.keyCiphertext.isBlank())
            throw new IllegalArgumentException("变更厂商或服务地址时请重新输入密钥，或明确清除旧密钥");

        ModelConfig item = new ModelConfig();
        item.id = id;
        item.name = required(input.name(), "配置名称");
        item.provider = provider.code();
        item.model = model;
        // 空字符串是未配置标志，绝不把掩码或环境变量密钥当作租户密钥写入。
        item.keyCiphertext = preserve ? old.keyCiphertext : key.isEmpty() ? "" : cipher.encrypt(key);
        if (id == null) configs.insert(item);
        else configs.updateById(item);
        route.id = item.id;
        if (previous == null) routes.insert(route);
        else routes.updateById(route);
        item.route = route;
        return view(item, route);
    }

    /** 删除前检查对话模型引用，扩展策略与主记录同步移除。 */
    @Transactional
    public void delete(Long id) {
        ModelConfig item = require(id, true);
        if (usedByAgent(item)) throw new IllegalArgumentException("该模型正在被智能体使用，请先解除绑定");
        routes.deleteById(id);
        configs.deleteById(id);
    }

    /** 连通性测试和运行使用相同的厂商、引擎、地址及凭据，避免仅验证默认地址。 */
    public Map<String, Object> test(Long id) {
        ModelConfig item = require(id, false);
        long start = System.nanoTime();
        String reply = models.test(item.provider, item.model);
        if (reply == null || reply.isBlank()) throw new IllegalStateException("模型未返回文本");
        // 不向前端回显不受信任的完整响应，避免网关将请求头等敏感信息混入回答。
        return Map.of("connected", true, "provider", item.provider, "model", item.model,
                "reply", "已收到有效回复", "latencyMs", (System.nanoTime() - start) / 1000000);
    }

    /** 只有同一租户的智能体引用才会阻止修改或删除。 */
    private boolean usedByAgent(ModelConfig item) {
        return agents.countByProviderAndModel(item.provider, item.model) > 0;
    }

    /** 按主键查询模型，写操作在事务中串行化。 */
    private ModelConfig require(Long id, boolean lock) {
        QueryWrapper<ModelConfig> query = new QueryWrapper<ModelConfig>().eq("id", id);
        if (lock) query.last("FOR UPDATE");
        ModelConfig item = configs.selectOne(query);
        if (item == null) throw new IllegalArgumentException("模型配置不存在");
        return item;
    }

    /** 历史配置未指定路由时按旧版直连策略展示，避免为读操作写入数据。 */
    private ModelRoute defaults(ProviderCatalog.Provider provider) {
        ModelRoute route = new ModelRoute();
        route.baseUrl = provider.baseUrl();
        route.engine = provider.defaultEngine();
        route.enabled = true;
        route.toolsEnabled = !provider.gateway() && !"PERPLEXITY".equals(provider.code());
        route.timeoutSeconds = 90;
        return route;
    }

    /** 区分“已填写密钥”和“满足调用条件”，不将尚未验证的配置标记为已连通。 */
    private Map<String, Object> view(ModelConfig item, ModelRoute route) {
        ProviderCatalog.Provider provider = ProviderCatalog.require(item.provider);
        boolean customLegacy = route == null && !endpoints.legacyUsesOfficial(provider);
        if (route == null) route = defaults(provider);
        boolean key = item.keyCiphertext != null && !item.keyCiphertext.isBlank();
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("id", item.id);
        row.put("name", item.name);
        row.put("provider", item.provider);
        row.put("model", item.model);
        row.put("engine", route.engine);
        row.put("legacyCustomEndpoint", customLegacy);
        // 保留空输入，要求管理员明确填写新路由，不回显环境变量中的私有网关信息。
        row.put("baseUrl", customLegacy ? "" : route.baseUrl);
        row.put("timeoutSeconds", route.timeoutSeconds);
        row.put("enabled", route.enabled);
        row.put("toolsEnabled", route.toolsEnabled);
        row.put("keyConfigured", key);
        row.put("target", target(item));
        row.put("health", health.snapshot(item.id, receipts.modelVersion(item)));
        row.put("ready", route.enabled && (key || !provider.keyRequired()));
        return row;
    }

    /**
     * 计算前端所见的模型目标摘要，防止选择之后被他人改成别的供应商、引擎或服务入口。
     * <p>
     * 此值只依赖允许展示的非秘密字段，不能用作授权。执行时另用内部版本校验密钥变更。
     *
     * @param model 当前租户模型实体和同一次查询中的路由
     * @return 用于检测表单是否过期的目标指纹
     */
    static String target(ModelConfig model) {
        String route = model.route == null ? "legacy" : model.route.engine + "|" + model.route.baseUrl;
        return ToolOperationLedger.digest(model.id + "|" + model.provider + "|" + model.model + "|" + route);
    }

    /** 与数据库中配置名称和模型标识的长度限制保持一致。 */
    private String required(String value, String field) {
        if (value == null || value.isBlank() || value.trim().length() > 120)
            throw new IllegalArgumentException(field + "不能为空且不能超过 120 字符");
        return value.trim();
    }
}
