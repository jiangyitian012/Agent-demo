package com.aic4j.service.impl.tool;

import com.aic4j.service.impl.outbound.OutboundLimits;

import com.aic4j.entity.AccessKey;
import com.aic4j.entity.AccessToolScope;
import com.aic4j.entity.Agent;
import com.aic4j.entity.AgentPlugin;
import com.aic4j.entity.ToolBinding;
import com.aic4j.entity.ToolServer;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AccessToolScopeMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentPluginMapper;
import com.aic4j.mapper.ToolBindingMapper;
import com.aic4j.mapper.ToolServerMapper;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.ToolServerService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 租户工具中心。一个服务负责连接、凭据与工具发现，智能体只保存审核后的函数快照。
 * <p>
 * 服务修改使用修订号防止并发覆盖。探测请求在事务外执行，完成后比较修订号，
 * 较早返回的发现结果不能覆盖管理员刚修改的地址、凭据或选择。
 */
@Service
public class ToolServerServiceImpl implements ToolServerService {
    private static final Logger LOG = LoggerFactory.getLogger(ToolServerServiceImpl.class);
    private final ToolServerMapper servers;
    private final ToolBindingMapper bindings;
    private final AgentMapper agents;
    private final AgentPluginMapper plugins;
    private final AccessKeyMapper keys;
    private final AccessToolScopeMapper grants;
    private final ToolDirectory directory;
    private final SecretCipher cipher;
    private final PluginTransport transport;
    private final ObjectMapper json;
    private final OutboundLimits limits;
    private final TransactionTemplate transactions;

    /** 复用独立工具的安全传输实现，管理端探测也占用租户并发预算。 */
    public ToolServerServiceImpl(ToolServerMapper servers, ToolBindingMapper bindings, AgentMapper agents,
            AgentPluginMapper plugins, AccessKeyMapper keys, AccessToolScopeMapper grants,
            ToolDirectory directory, SecretCipher cipher, SafeRemoteClient remote, ObjectMapper json,
            OutboundLimits limits, TransactionTemplate transactions) {
        this.servers = servers;
        this.bindings = bindings;
        this.agents = agents;
        this.plugins = plugins;
        this.keys = keys;
        this.grants = grants;
        this.directory = directory;
        this.cipher = cipher;
        this.transport = new PluginTransport(remote, cipher, json);
        this.json = json;
        this.limits = limits;
        this.transactions = transactions;
    }

    /** 仅查当前租户，使用明确的返回字段，禁止序列化完整服务实体。 */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ToolServer server : servers.selectList(new QueryWrapper<ToolServer>().orderByDesc("id")))
            result.add(view(server));
        return result;
    }

    /**
     * 新建或编辑服务。先核对旧配置再决定是否保留凭据。
     * @param id 空值表示新增
     * @param input 表单，只读取受支持的连接和展示字段
     * @return 不包含凭据的服务视图
     */
    @Transactional
    public Map<String, Object> save(Long id, JsonNode input) {
        if (input == null || !input.isObject()) throw new IllegalArgumentException("服务配置无效");
        boolean fresh = id == null;
        ToolServer service = fresh ? new ToolServer() : require(id, input.path("revision").asLong(), true);
        service.name = text(input, "name", 120, true);
        service.description = text(input, "description", 500, false);
        String protocol = text(input, "protocol", 20, true);
        if (!List.of("MCP_HTTP", "MCP_SSE", "MCP_WS", "HTTP_JSON", "LOCAL").contains(protocol))
            throw new IllegalArgumentException("服务协议无效");
        boolean local = "LOCAL".equals(protocol);
        String address = local ? "" : text(input, "endpointUrl", 2000, true);
        if (!local) SafeRemoteClient.pluginUrl(address, "MCP_WS".equals(protocol));
        String type = local ? "NONE" : text(input, "authType", 16, true);
        if (!List.of("NONE", "BEARER", "API_KEY").contains(type)) throw new IllegalArgumentException("认证方式无效");
        String header = "API_KEY".equals(type) ? text(input, "authHeader", 64, true) : "";
        if (!header.isEmpty() && !ToolConnection.validHeader(header))
            throw new IllegalArgumentException("仅支持 X-API-Key、API-Key、X-Auth-Token、X-Access-Token 或指定 MCP 密钥头");
        boolean changed = fresh || !type.equals(service.authType) || !header.equals(service.authHeader)
                || !protocol.equals(service.protocol) || !address.equals(service.endpointUrl);
        String key = text(input, "authToken", 2000, false);
        boolean clear = input.path("clearAuth").asBoolean(false) || "NONE".equals(type);
        if (!key.isEmpty() && (clear || !key.matches("[!-~]+")))
            throw new IllegalArgumentException("工具凭据格式无效或与清空选项冲突");
        if (changed && !clear && key.isEmpty() && service.authCipher != null)
            throw new IllegalArgumentException("变更地址或认证方式请重新填写凭据或明确清空");
        if (!clear && (!key.isEmpty() || service.authCipher != null)
                && (address.startsWith("http://") || address.startsWith("ws://")))
            throw new IllegalArgumentException("携带凭据的工具服务必须使用 HTTPS 或 WSS");
        if (clear) service.authCipher = null;
        if (!key.isEmpty()) service.authCipher = cipher.encrypt(key);
        changed = changed || !key.isEmpty() || input.path("clearAuth").asBoolean(false);
        service.protocol = protocol;
        service.endpointUrl = address;
        service.authType = type;
        service.authHeader = header;
        service.enabled = input.path("enabled").asBoolean(fresh || Boolean.TRUE.equals(service.enabled));
        if (changed) {
            service.toolsJson = "[]";
            service.verifyStatus = "UNTESTED";
            service.verifiedAt = null;
        }
        if (local || "HTTP_JSON".equals(protocol)) {
            ArrayNode previous = directory.items(service);
            ObjectNode item = local ? ToolDefinitions.clock() : ToolDefinitions.definition(input.path("tool"), previous);
            if (local && !previous.isEmpty()) item = ToolDefinitions.definition(item, previous);
            service.toolsJson = json.createArrayNode().add(item).toString();
            service.verifyStatus = "MANUAL";
        }
        if (fresh) {
            service.tenantId = TenantContext.require();
            service.createdAt = service.updatedAt = LocalDateTime.now();
            service.revision = 1L;
            servers.insert(service);
            directory.audit("TOOL_SERVER_CREATE", service.id);
        } else persist(service, "TOOL_SERVER_UPDATE");
        return view(service);
    }

    /**
     * 只执行握手和分页列举，失败时保留上次目录便于对比，但禁止继续使用。
     * 网络发生异常时不将请求、认证信息或远端响应正文写入审计。
     */
    public Map<String, Object> discover(long id, long revision) {
        final ToolServer service = require(id, revision, false);
        if (!service.protocol.startsWith("MCP_")) throw new IllegalArgumentException("该协议使用人工审核，无需自动发现");
        if (!Boolean.TRUE.equals(service.enabled) || !credentialReady(service))
            throw new IllegalArgumentException("请先启用服务并补充凭据");
        AgentPlugin connection = new AgentPlugin();
        ToolDirectory.apply(service, connection);
        String message;
        try (OutboundLimits.Permit permit = limits.acquire()) {
            try {
                ArrayNode discovered = transport.discover(connection);
                ArrayNode previous = directory.items(service);
                ArrayNode normalized = json.createArrayNode();
                for (JsonNode raw : discovered) normalized.add(ToolDefinitions.definition(raw, previous));
                service.toolsJson = normalized.toString();
                service.verifyStatus = "PASSED";
                message = "连接成功，发现 " + normalized.size() + " 个工具。请审核新工具后启用。";
            } catch (Exception error) {
                service.verifyStatus = "FAILED";
                // 协议组件的固定提示可以帮助区分白名单、认证和 Schema 错误，底层网络异常不回显。
                // 只记录服务编号、异常类别和程序位置，远端的异常消息可能包含令牌或请求正文。
                StackTraceElement[] trace = error.getStackTrace();
                LOG.warn("MCP_DISCOVERY_FAILED id={} type={} location={}", id, error.getClass().getSimpleName(),
                        trace.length == 0 ? "unknown" : trace[0].toString());
                message = safeFailure(error);
            }
        }
        service.verifiedAt = LocalDateTime.now();
        Map<String, Object> result = transactions.execute(new TransactionCallback<Map<String, Object>>() {
            public Map<String, Object> doInTransaction(TransactionStatus status) {
                persist(service, "PASSED".equals(service.verifyStatus) ? "TOOL_PROBE_OK" : "TOOL_PROBE_FAILED");
                return view(service);
            }
        });
        result.put("message", message);
        return result;
    }

    /** 仅放行平台生成的诊断，过滤可能包含私密参数的第三方异常。 */
    private String safeFailure(Exception error) {
        if (error.getStackTrace().length > 0 && error.getStackTrace()[0].getClassName().startsWith("com.aic4j.")
                && (error instanceof IllegalArgumentException || error instanceof IllegalStateException)
                && error.getMessage() != null && error.getMessage().length() < 160)
            return "发现失败，" + error.getMessage();
        return "发现失败，请检查服务地址、网络、认证和 MCP 协议";
    }

    /** 只接受目录内存在的名称，由服务端改写对应开关，拒绝用户提交伪造的 Schema。 */
    @Transactional
    public Map<String, Object> select(long id, long revision, List<String> names) {
        ToolServer server = require(id, revision, true);
        if (!ToolDefinitions.ready(server)) throw new IllegalArgumentException("请先启用并验证服务");
        if (names == null || names.size() > 128) throw new IllegalArgumentException("请选择有效的工具列表");
        Set<String> selected = new HashSet<String>(names);
        if (selected.size() != names.size()) throw new IllegalArgumentException("工具名称重复");
        ArrayNode items = directory.items(server);
        for (JsonNode item : items)
            ((ObjectNode) item).put("enabled", selected.remove(item.path("name").asText()));
        if (!selected.isEmpty()) throw new IllegalArgumentException("工具不在当前服务目录中");
        server.toolsJson = items.toString();
        persist(server, "TOOL_SELECTION");
        return view(server);
    }

    /** 服务与挂载不级联删除，避免误删造成多个智能体同时失效。 */
    @Transactional
    public void delete(long id, long revision) {
        require(id, revision, true);
        if (count(id) != 0) throw new IllegalArgumentException("该服务仍有智能体挂载，请先逐项移除挂载");
        servers.deleteById(id);
        directory.audit("TOOL_SERVER_DELETE", id);
    }

    /** 以智能体行锁串行化别名和挂载数量检查，目录工具不复制任何凭据或目标地址。 */
    @Transactional
    public Map<String, Object> bind(long agentId, long serverId, long revision, String name, String toolId) {
        if (agents.selectOne(new QueryWrapper<Agent>().eq("id", agentId).last("FOR UPDATE")) == null)
            throw new IllegalArgumentException("智能体不存在");
        ToolServer service = require(serverId, revision, true);
        if (!ToolDefinitions.ready(service)) throw new IllegalArgumentException("服务尚未就绪");
        if (toolId == null || !toolId.matches("[A-Za-z0-9_-]{1,64}") || toolId.startsWith("builtin_tools_"))
            throw new IllegalArgumentException("工具 ID 仅支持字母、数字、下划线和连字符，不能使用系统前缀");
        JsonNode selected = null;
        for (JsonNode item : directory.items(service))
            if (item.path("name").asText().equals(name) && item.path("enabled").asBoolean()) selected = item;
        if (selected == null) throw new IllegalArgumentException("工具未审核、已关闭或不存在");
        List<AgentPlugin> existing = plugins.selectList(new QueryWrapper<AgentPlugin>().eq("agent_id", agentId));
        if (existing.size() >= 20) throw new IllegalArgumentException("一个智能体最多挂载 20 个工具");
        for (AgentPlugin old : existing) {
            if (old.toolId.equalsIgnoreCase(toolId)) throw new IllegalArgumentException("工具 ID 已存在");
            if ("CATALOG".equals(old.protocol) && name.equals(old.remoteName)) {
                ToolBinding source = bindings.selectById(old.id);
                if (source != null && source.serverId.equals(service.id))
                    throw new IllegalArgumentException("该工具已挂载，请先移除原挂载再重新添加");
            }
        }
        AgentPlugin plugin = new AgentPlugin();
        plugin.agentId = agentId;
        plugin.toolId = toolId;
        plugin.name = name;
        plugin.protocol = "CATALOG";
        plugin.description = selected.path("description").asText();
        plugin.schemaJson = selected.path("inputSchema").toString();
        plugin.endpointUrl = "";
        plugin.remoteName = name;
        plugin.enabled = true;
        plugin.createdAt = plugin.updatedAt = LocalDateTime.now();
        plugins.insert(plugin);
        ToolBinding binding = new ToolBinding();
        binding.id = plugin.id;
        binding.tenantId = TenantContext.require();
        binding.serverId = service.id;
        binding.signature = ToolDefinitions.signature(service, selected);
        bindings.insert(binding);
        directory.audit("TOOL_BIND", plugin.id);
        return Map.of("id", plugin.id, "toolId", plugin.toolId, "serverId", service.id);
    }

    /** 返回当前凭据所在智能体的挂载列表，不从共享实体范围复制授权。 */
    public Map<String, Object> grants(long accessKeyId) {
        return snapshot(key(accessKeyId, false), false, null);
    }

    /**
     * 锁定凭据和关联挂载，以完整替换方式修改授权。
     * @param version 上次读取时的挂载与授权摘要，防止覆盖其他管理员的操作
     * @param pluginIds 已审核的挂载主键，传空数组撤销全部
     */
    @Transactional
    public Map<String, Object> grant(long accessKeyId, String version, List<Long> pluginIds) {
        AccessKey key = key(accessKeyId, true);
        if (pluginIds == null || pluginIds.size() > 20 || new HashSet<Long>(pluginIds).size() != pluginIds.size())
            throw new IllegalArgumentException("授权列表无效");
        Set<Long> available = new HashSet<Long>();
        Map<String, Object> before = snapshot(key, true, available);
        if (!Objects.equals(version, before.get("version"))) throw conflict();
        if (!available.containsAll(pluginIds)) throw new IllegalArgumentException("只能授权该智能体当前可用的工具");
        if (!pluginIds.isEmpty() && !Boolean.TRUE.equals(key.enabled)) throw new IllegalArgumentException("该凭据已停用");
        grants.delete(new QueryWrapper<AccessToolScope>().eq("access_key_id", accessKeyId));
        for (Long id : pluginIds) {
            AccessToolScope row = new AccessToolScope();
            row.tenantId = TenantContext.require();
            row.accessKeyId = accessKeyId;
            row.pluginId = id;
            row.createdAt = LocalDateTime.now();
            grants.insert(row);
        }
        directory.audit("TOOL_GRANT", accessKeyId);
        return snapshot(key, false, null);
    }

    /** 计算授权摘要时包含工具定义版本，不把连接密文、认证头和原始参数写入响应。 */
    private Map<String, Object> snapshot(AccessKey key, boolean lock, Set<Long> available) {
        QueryWrapper<AgentPlugin> query = new QueryWrapper<AgentPlugin>().eq("agent_id", key.agentId).orderByAsc("id");
        if (lock) query.last("FOR UPDATE");
        List<AgentPlugin> mounted = plugins.selectList(query);
        Set<Long> allowed = new HashSet<Long>();
        for (AccessToolScope row : grants.selectList(new QueryWrapper<AccessToolScope>().eq("access_key_id", key.id)))
            allowed.add(row.pluginId);
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        ArrayNode version = json.createArrayNode().add(key.id).add(key.agentId).add(key.enabled);
        for (AgentPlugin plugin : mounted) {
            ToolDirectory.Status status = directory.status(plugin);
            if (status.ready() && available != null) available.add(plugin.id);
            version.add(plugin.id).add(plugin.toolId).add(plugin.schemaJson).add(plugin.description)
                    .add(plugin.endpointUrl).add(plugin.authCipher).add(String.valueOf(plugin.updatedAt))
                    .add(status.ready()).add(allowed.contains(plugin.id));
            items.add(Map.of("id", plugin.id, "name", plugin.name, "toolId", plugin.toolId,
                    "description", plugin.description, "serverName", status.serverName(),
                    "enabled", status.ready(), "granted", allowed.contains(plugin.id), "reason", status.reason()));
        }
        return Map.of("agentId", key.agentId, "enabled", key.enabled, "items", items,
                "version", ToolOperationLedger.digest(version.toString()));
    }

    /** 按主键在当前租户查询接入凭据，禁止使用仅供首次认证的跨租户查询。 */
    private AccessKey key(long id, boolean lock) {
        QueryWrapper<AccessKey> query = new QueryWrapper<AccessKey>().eq("id", id);
        if (lock) query.last("FOR UPDATE");
        AccessKey key = keys.selectOne(query);
        if (key == null || !Objects.equals(key.tenantId, TenantContext.require()))
            throw new IllegalArgumentException("接入凭据不存在或无权访问");
        return key;
    }

    /** 写操作必须基于最新服务修订号，避免在过期的浏览器页面上覆盖新配置。 */
    private ToolServer require(long id, long revision, boolean lock) {
        QueryWrapper<ToolServer> query = new QueryWrapper<ToolServer>().eq("id", id);
        if (lock) query.last("FOR UPDATE");
        ToolServer item = servers.selectOne(query);
        if (item == null) throw new IllegalArgumentException("工具服务不存在或无权访问");
        if (item.revision != revision) throw conflict();
        return item;
    }

    /** 利用条件更新阻止旧探测回包覆盖新配置，审计与更新保持同一事务。 */
    private void persist(ToolServer server, String action) {
        long revision = server.revision;
        server.updatedAt = LocalDateTime.now();
        server.revision = revision + 1;
        int changed = servers.update(server, new UpdateWrapper<ToolServer>().eq("id", server.id).eq("revision", revision));
        if (changed != 1) throw conflict();
        directory.audit(action, server.id);
    }

    /** 复用已有接口中的 409 冲突响应。 */
    private MemoryConflictException conflict() {
        return new MemoryConflictException("工具配置或授权已变化，请刷新后重新审核");
    }

    /** 根据认证方式判断服务是否可发起网络请求。 */
    private boolean credentialReady(ToolServer service) {
        return "NONE".equals(service.authType) || service.authCipher != null && !service.authCipher.isBlank();
    }

    /** 统计当前租户中所有智能体的挂载，失效挂载仍须主动清理。 */
    private long count(long id) {
        return bindings.selectCount(new QueryWrapper<ToolBinding>().eq("server_id", id));
    }

    /** 对外接口明确列出可读字段，避免新增私密字段时意外泄漏。 */
    private Map<String, Object> view(ToolServer item) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("id", item.id);
        row.put("name", item.name);
        row.put("description", item.description);
        row.put("protocol", item.protocol);
        row.put("endpointUrl", item.endpointUrl);
        row.put("authType", item.authType);
        row.put("authHeader", item.authHeader);
        row.put("authConfigured", item.authCipher != null && !item.authCipher.isBlank());
        row.put("credentialReady", credentialReady(item));
        row.put("ready", ToolDefinitions.ready(item));
        row.put("enabled", item.enabled);
        row.put("revision", item.revision);
        row.put("verifiedAt", item.verifiedAt);
        row.put("verifyStatus", item.verifyStatus);
        row.put("updatedAt", item.updatedAt);
        row.put("tools", directory.items(item));
        row.put("bindingCount", count(item.id));
        return row;
    }

    /** 表单值限制类型与长度，不把对象或数组当作密钥文本。 */
    private String text(JsonNode input, String name, int limit, boolean required) {
        JsonNode node = input.path(name);
        String value = node.asText("").trim();
        if (input.hasNonNull(name) && !node.isTextual() || required && value.isBlank() || value.length() > limit)
            throw new IllegalArgumentException(name + " 字段为空、类型有误或超出长度限制");
        return value;
    }
}
