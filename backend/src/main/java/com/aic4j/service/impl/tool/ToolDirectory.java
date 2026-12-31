package com.aic4j.service.impl.tool;

import com.aic4j.entity.AccessKey;
import com.aic4j.entity.AccessToolScope;
import com.aic4j.entity.AgentPlugin;
import com.aic4j.entity.SecurityAudit;
import com.aic4j.entity.ToolBinding;
import com.aic4j.entity.ToolServer;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AgentPluginMapper;
import com.aic4j.mapper.AccessToolScopeMapper;
import com.aic4j.mapper.SecurityAuditMapper;
import com.aic4j.mapper.ToolBindingMapper;
import com.aic4j.mapper.ToolServerMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 工具运行时权限与挂载状态的唯一校验入口。
 * <p>
 * 预规划只展示当前身份允许的工具，正式执行和断点恢复再次查库。
 * 第三方按原始接入凭据授权，不根据共享记忆范围、请求 userId 或模型输出推断权限。
 */
@Component
public class ToolDirectory {
    private final ToolServerMapper servers;
    private final AgentPluginMapper plugins;
    private final ToolBindingMapper bindings;
    private final AccessToolScopeMapper grants;
    private final AccessKeyMapper keys;
    private final PermissionService permissions;
    private final SecurityAuditMapper audits;
    private final ObjectMapper json;

    /** 所有业务查询都经过 MyBatis-Plus 租户拦截器。 */
    public ToolDirectory(ToolServerMapper servers, AgentPluginMapper plugins, ToolBindingMapper bindings, AccessToolScopeMapper grants,
            AccessKeyMapper keys, PermissionService permissions, SecurityAuditMapper audits, ObjectMapper json) {
        this.servers = servers;
        this.plugins = plugins;
        this.bindings = bindings;
        this.grants = grants;
        this.keys = keys;
        this.permissions = permissions;
        this.audits = audits;
        this.json = json;
    }

    /** 运行范围仅在本次校验期间使用，绝不写回会话作为后续授权依据。 */
    record Scope(boolean console, Set<Long> ids) {
        boolean allows(long id) { return console || ids.contains(id); }
    }

    /** 控制台可查看挂载状态和来源，但不能通过该对象读取仪表板以外的连接信息。 */
    record Status(boolean ready, Long serverId, String serverName, String reason) {}

    /**
     * 计算当前调用者可用的挂载范围。缺少身份、混用身份和无权限均返回空集。
     * @param agentId 已鉴权智能体
     * @param keyId 原始第三方凭据编号，控制台为零
     * @return 可供规划或执行的挂载范围
     */
    Scope scope(long agentId, long keyId) {
        ConsoleIdentity actor = ConsoleContext.optional();
        long tenant = TenantContext.require();
        Scope none = new Scope(false, Set.of());
        if (tenant <= 0) return none;
        if (keyId > 0) {
            if (actor != null || !permissions.tenantAllows("tenant.tools.use")) return none;
            AccessKey key = keys.selectById(keyId);
            if (key == null || !Objects.equals(key.tenantId, tenant) || !Objects.equals(key.agentId, agentId)
                    || !Boolean.TRUE.equals(key.enabled)) return none;
            Set<Long> ids = new HashSet<Long>();
            for (AccessToolScope row : grants.selectList(new QueryWrapper<AccessToolScope>().eq("access_key_id", keyId)))
                ids.add(row.pluginId);
            return new Scope(false, Set.copyOf(ids));
        }
        if (keyId != 0 || actor == null || actor.subjectTenantId() != tenant || actor.workspaceTenantId() != tenant)
            return none;
        return new Scope(permissions.effective(actor).contains("tenant.tools.use"), Set.of());
    }

    /**
     * 生成当前凭据工具授权的稳定摘要。撤销后重新授权同一挂载会产生新的授权行，
     * 防止旧会话和旧确认在再次授权后意外恢复。服务停用、重新发现或切换地址也会更新版本。
     * <p>
     * 每张表批量读取一次，按主键排序。即使查询顺序变化，同一份授权也会生成相同的值。
     * 仅在内存中计算摘要，状态和返回值不包含地址、原始凭据或者密文。
     *
     * @param agentId 智能体编号，限定挂载所属的范围
     * @param keyId 第三方的原始接入凭据编号，控制台传 0
     * @return 当前主体可用工具的版本摘要；没有可用授权时返回 none
     */
    public String accessStamp(long agentId, long keyId) {
        Scope scope = scope(agentId, keyId);
        if (!scope.console() && scope.ids().isEmpty()) return "none";
        ArrayNode values = json.createArrayNode();
        if (!scope.console()) {
            for (AccessToolScope row : grants.selectList(new QueryWrapper<AccessToolScope>()
                    .eq("access_key_id", keyId).orderByAsc("id"))) {
                if (scope.allows(row.pluginId)) values.addArray().add(row.id).add(row.pluginId);
            }
        }
        // 兼容旧的独立挂载。只纳入当前主体能看到的工具，避免改动其他接入方时误伤本会话。
        Set<Long> linked = new HashSet<Long>();
        for (AgentPlugin plugin : plugins.selectList(new QueryWrapper<AgentPlugin>()
                .eq("agent_id", agentId).in(!scope.console(), "id", scope.ids()).orderByAsc("id"))) {
            values.addArray().add(plugin.id).add(plugin.toolId).add(plugin.name).add(plugin.protocol)
                    .add(plugin.endpointUrl).add(plugin.remoteName).add(plugin.authCipher).add(plugin.enabled)
                    .add(plugin.schemaJson).add(plugin.description).add(String.valueOf(plugin.updatedAt));
            if ("CATALOG".equals(plugin.protocol)) linked.add(plugin.id);
        }
        if (values.isEmpty()) return "none";
        if (!linked.isEmpty()) appendVersions(linked, values);
        return ToolOperationLedger.digest(values.toString());
    }

    /**
     * 把选中的工具签名和所依赖服务的版本加到摘要输入，连接密文不参与查表。
     * @param linked 目录挂载的主键集合，调用方保证非空
     * @param values 本次请求临时构建的摘要内容
     */
    private void appendVersions(Set<Long> linked, ArrayNode values) {
        Set<Long> sources = new HashSet<Long>();
        for (ToolBinding binding : bindings.selectList(new QueryWrapper<ToolBinding>()
                .in("id", linked).orderByAsc("id"))) {
            values.addArray().add(binding.id).add(binding.serverId).add(binding.signature);
            sources.add(binding.serverId);
        }
        if (sources.isEmpty()) return;
        for (ToolServer server : servers.selectList(new QueryWrapper<ToolServer>()
                .select("id", "revision").in("id", sources).orderByAsc("id"))) {
            values.addArray().add(server.id).add(server.revision);
        }
    }

    /** 将数据库中的目录解析为数组，异常时拒绝使用损坏的挂载。 */
    ArrayNode items(ToolServer server) {
        try {
            JsonNode result = json.readTree(server.toolsJson);
            if (result instanceof ArrayNode array) return array;
        } catch (Exception ignored) {
            // 存量内容损坏时不把原始 JSON 暴露给浏览器。
        }
        throw new IllegalStateException("工具目录不可读，请重新发现");
    }

    /** 管理端和预规划只读取挂载状态，不将连接凭据写入查询结果。 */
    Status status(AgentPlugin plugin) { return inspect(plugin, false); }

    /**
     * 创建一次性执行副本。MyBatis 同一事务内可能重复返回同一个实体对象，
     * 禁止原地改写协议、端点和密文，否则后续读取可能绕过目录校验。
     */
    AgentPlugin resolve(AgentPlugin source) {
        AgentPlugin item = new AgentPlugin();
        item.id = source.id;
        item.agentId = source.agentId;
        item.toolId = source.toolId;
        item.name = source.name;
        item.description = source.description;
        item.protocol = source.protocol;
        item.endpointUrl = source.endpointUrl;
        item.remoteName = source.remoteName;
        item.schemaJson = source.schemaJson;
        item.authCipher = source.authCipher;
        item.enabled = source.enabled;
        item.updatedAt = source.updatedAt;
        if (!inspect(item, true).ready()) throw new SecurityException("挂载配置或服务状态已变化");
        return item;
    }

    /**
     * 依据服务开关、工具开关、定义摘要和挂载快照判断是否有效。
     * @param plugin 当前智能体拥有的独立工具或目录挂载
     * @param hydrate 仅在实际执行前为临时实体补全连接参数；不得持久化该临时实体
     * @return 可展示的可用状态及原因
     */
    private Status inspect(AgentPlugin plugin, boolean hydrate) {
        boolean enabled = Boolean.TRUE.equals(plugin.enabled);
        if (!"CATALOG".equals(plugin.protocol))
            return new Status(enabled, null, "", enabled ? "可用" : "已停用");
        ToolBinding binding = bindings.selectById(plugin.id);
        ToolServer server = binding == null ? null : servers.selectById(binding.serverId);
        if (server == null) return new Status(false, null, "", "服务失效，请移除挂载");
        if (!enabled || !ToolDefinitions.ready(server))
            return new Status(false, server.id, server.name, "服务停用、缺少凭据或尚未验证");
        for (JsonNode item : items(server)) {
            if (!item.path("name").asText().equals(plugin.remoteName)) continue;
            if (!binding.signature.equals(ToolDefinitions.signature(server, item))
                    || !item.path("description").asText().equals(plugin.description)
                    || !item.path("inputSchema").toString().equals(plugin.schemaJson))
                return new Status(false, server.id, server.name, "定义或连接已变更，请重新挂载");
            if (!item.path("enabled").asBoolean(false))
                return new Status(false, server.id, server.name, "工具未启用");
            if (hydrate) {
                apply(server, plugin);
                plugin.serverRevision = server.revision;
            }
            return new Status(true, server.id, server.name, "可用");
        }
        return new Status(false, server.id, server.name, "服务已移除此工具");
    }

    /** 连接数据仅从数据库取值，不接受由浏览器或模型指定地址和凭据。 */
    static void apply(ToolServer server, AgentPlugin item) {
        item.protocol = server.protocol;
        item.serverId = server.id;
        item.endpointUrl = server.endpointUrl;
        item.authCipher = "NONE".equals(server.authType) ? null : server.authCipher;
        item.authHeader = "API_KEY".equals(server.authType) ? server.authHeader : "";
    }

    /** 卸载工具须同时撤销全部第三方授权，避免以后同名挂载继承权限。 */
    public void detach(long pluginId) {
        revoke(pluginId);
        bindings.deleteById(pluginId);
    }

    /** 独立工具编辑后需要管理员重新核对授权。 */
    void revoke(long pluginId) {
        grants.delete(new QueryWrapper<AccessToolScope>().eq("plugin_id", pluginId));
    }

    /** 管理活动沿用安全审计表，只写入操作类型与编号，不写入密钥、参数或正文。 */
    void audit(String action, long id) {
        ConsoleIdentity actor = ConsoleContext.require();
        SecurityAudit row = new SecurityAudit();
        row.operatorId = actor.userId();
        row.subjectTenantId = actor.subjectTenantId();
        row.targetTenantId = TenantContext.require();
        row.targetId = id;
        row.action = action;
        row.createdAt = LocalDateTime.now();
        audits.insert(row);
    }
}
