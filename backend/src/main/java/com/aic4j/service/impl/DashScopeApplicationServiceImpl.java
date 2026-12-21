package com.aic4j.service.impl;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryMount;
import com.aic4j.entity.Tenant;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.model.ModelCallContext;
import com.aic4j.model.KnowledgeTagFilter;
import com.aic4j.security.TenantContext;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.AccessKeyService;
import com.aic4j.service.AttachmentService;
import com.aic4j.service.AgentPluginService;
import com.aic4j.service.DashScopeApplicationService;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.service.GraphService;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.UserTokenService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

/** 将百炼请求转换为现有 LangGraph4j 图；Redis 会话绑定接入方与各库实体。 */
@Service
public class DashScopeApplicationServiceImpl implements DashScopeApplicationService {
    private static final String MEMORY_TOOL = "builtin_tools_agentstudio_memory";
    private static final String KNOWLEDGE_TOOL = "builtin_tools_search_knowledgebases";
    private final AccessKeyService keys;
    private final UserTokenService tokens;
    private final ExternalSubjectService subjects;
    private final AgentMapper agents;
    private final MemoryMountMapper mounts;
    private final TenantMapper tenants;
    private final GraphService graph;
    private final RedissonClient redis;
    private final ObjectMapper json;
    private final AttachmentService attachments;
    private final SecretCipher cipher;
    private final AgentPluginService plugins;

    public DashScopeApplicationServiceImpl(AccessKeyService keys, UserTokenService tokens,
            ExternalSubjectService subjects, AgentMapper agents, MemoryMountMapper mounts,
            TenantMapper tenants, GraphService graph, RedissonClient redis, ObjectMapper json,
            AttachmentService attachments, SecretCipher cipher, AgentPluginService plugins) {
        this.keys = keys; this.tokens = tokens; this.subjects = subjects; this.agents = agents;
        this.mounts = mounts; this.tenants = tenants; this.graph = graph; this.redis = redis; this.json = json;
        this.attachments = attachments; this.cipher = cipher; this.plugins = plugins;
    }

    public Invocation prepare(String appId, String authorization, String workspace, JsonNode body) {
        long agentId = identifier(appId, "应用 ID");
        long scope; long tenant; long accessKeyId; String tokenSubject = ""; String tokenUser = null;
        if (authorization != null && authorization.startsWith("Bearer aic4ju_")) {
            UserTokenService.Identity identity = tokens.authenticate(authorization, agentId);
            scope = identity.scopeId(); tokenSubject = identity.subjectId(); tokenUser = identity.externalId(); accessKeyId = identity.accessKeyId();
            tenant = TenantContext.require();
        } else {
            AccessKeyService.Credential credential = keys.authenticateCredential(authorization, agentId);
            scope = credential.scopeId(); tenant = credential.tenantId(); accessKeyId = credential.keyId();
        }
        validateWorkspace(workspace, tenant);
        if (body == null || !body.isObject() || !body.path("input").isObject())
            throw new IllegalArgumentException("请求必须包含 input 对象");
        JsonNode input = body.path("input");
        supported(input, Set.of("prompt", "session_id", "biz_params", "file_list", "image_list"), "input");
        String prompt = requiredText(input, "prompt", 8000);
        JsonNode parameters = body.path("parameters");
        if (!parameters.isMissingNode() && !parameters.isNull() && !parameters.isObject())
            throw new IllegalArgumentException("parameters 必须是对象");
        supported(parameters, Set.of("incremental_output", "enable_thinking", "has_thoughts", "model_id"), "parameters");
        boolean incremental = optionalBoolean(parameters, "incremental_output", false);
        Boolean thinking = parameters.hasNonNull("enable_thinking")
                ? Boolean.valueOf(optionalBoolean(parameters, "enable_thinking", false)) : null;
        boolean thoughts = optionalBoolean(parameters, "has_thoughts", false);
        String modelId = optionalText(parameters, "model_id", 120);
        List<String> fileUrls = stringList(input.path("file_list"), 5, 8192, "file_list");
        List<String> imageSources = stringList(input.path("image_list"), 10, 12 * 1024 * 1024, "image_list");
        Agent agent = agents.selectById(agentId);
        if (agent == null) throw new SecurityException("应用不存在或无权访问");
        Map<String, MemoryMount> available = new TreeMap<String, MemoryMount>();
        for (MemoryMount mount : mounts.selectList(new QueryWrapper<MemoryMount>().eq("agent_id", agentId)))
            available.put(String.valueOf(mount.libraryId), mount);
        if (available.isEmpty() && agent.memoryLibraryId != null) {
            MemoryMount implicit = new MemoryMount(); implicit.libraryId = agent.memoryLibraryId;
            available.put(String.valueOf(implicit.libraryId), implicit);
        }
        Map<String, String> rawEntities = new TreeMap<String, String>();
        for (Map.Entry<String, MemoryMount> entry : available.entrySet()) {
            String configured = entry.getValue().defaultEntityId;
            rawEntities.put(entry.getKey(), configured == null ? "" : configured);
        }
        JsonNode business = input.path("biz_params");
        if (!business.isMissingNode() && !business.isNull() && !business.isObject())
            throw new IllegalArgumentException("biz_params 必须是对象");
        supported(business, Set.of("user_prompt_params", "user_defined_params"), "biz_params");
        JsonNode tools = business.path("user_defined_params");
        if (!tools.isMissingNode() && !tools.isNull() && !tools.isObject())
            throw new IllegalArgumentException("user_defined_params 必须是对象");
        Map<String, JsonNode> pluginParameters = plugins.validateParameters(agentId, tools);
        Map<Long, List<List<String>>> knowledgeTags = knowledgeFilters(tools.path(KNOWLEDGE_TOOL), agent);
        if (tools.hasNonNull(MEMORY_TOOL) && !tools.path(MEMORY_TOOL).isObject())
            throw new IllegalArgumentException("记忆库工具参数必须是对象");
        supported(tools.path(MEMORY_TOOL), Set.of("memory_stores"), MEMORY_TOOL);
        JsonNode stores = tools.path(MEMORY_TOOL).path("memory_stores");
        if (!stores.isMissingNode() && !stores.isNull()) {
            if (!stores.isArray() || stores.size() > 30) throw new IllegalArgumentException("memory_stores 格式无效");
            List<String> seen = new ArrayList<String>();
            for (JsonNode store : stores) {
                if (!store.isObject()) throw new IllegalArgumentException("记忆库配置格式无效");
                String library = requiredText(store, "memory_store_id", 19);
                identifier(library, "记忆库 ID");
                if (!available.containsKey(library) || seen.contains(library))
                    throw new IllegalArgumentException("记忆库未挂载或重复配置");
                seen.add(library);
                String entity = requiredText(store, "entity_id", 120);
                MemoryEntityId.require(entity);
                int length = entity.codePointCount(0, entity.length());
                if (length < 4 || length > 64) throw new IllegalArgumentException("实体 ID 须为 4 至 64 个字符");
                rawEntities.put(library, entity);
            }
        }
        // 用户令牌用于终端调用时，任何库都不能覆盖该用户身份。
        if (tokenUser != null) for (Map.Entry<String, String> entry : rawEntities.entrySet()) {
            if (!entry.getValue().isEmpty() && !tokenUser.equals(entry.getValue()))
                throw new SecurityException("记忆实体与用户令牌不一致");
            if (entry.getValue().isEmpty()) entry.setValue(tokenUser);
        }
        Map<String, String> scoped = new TreeMap<String, String>();
        String displayUser = tokenUser == null ? "" : tokenUser;
        for (Map.Entry<String, String> entry : rawEntities.entrySet()) {
            if (entry.getValue().isEmpty()) scoped.put(entry.getKey(), "");
            else {
                scoped.put(entry.getKey(), subjects.preview(scope, entry.getValue()));
                if (displayUser.isEmpty()) displayUser = entry.getValue();
            }
        }
        Map<String, String> variables = promptVariables(business.path("user_prompt_params"));
        String session = optionalText(input, "session_id", 64);
        String requestId = UUID.randomUUID().toString();
        Map<String, Object> owner = new LinkedHashMap<String, Object>();
        owner.put("tenant", tenant); owner.put("agent", agentId); owner.put("scope", scope);
        owner.put("tokenSubject", tokenSubject); owner.put("entities", scoped);
        String serialized = serialize(owner);
        if (session == null) {
            for (int attempt = 0; attempt < 3; attempt++) {
                session = UUID.randomUUID().toString().replace("-", "");
                if (bucket(session).trySet(serialized, 1, TimeUnit.HOURS)) break;
                session = null;
            }
            if (session == null) throw new IllegalStateException("无法创建会话");
        } else {
            if (!session.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("会话 ID 格式无效");
            RBucket<String> stored = bucket(session);
            String previous = stored.get();
            if (previous == null) throw new IllegalArgumentException("会话不存在或已过期");
            if (!previous.equals(serialized)) throw new MemoryConflictException("会话与当前接入方或记忆实体不一致");
            stored.expire(Duration.ofHours(1));
        }
        // 只有完成会话归属检查后才创建新的实体映射。
        for (String entity : rawEntities.values()) if (!entity.isEmpty()) subjects.scoped(scope, entity);
        if (displayUser.isEmpty()) displayUser = session;
        return new Invocation(tenant, agentId, session, "app-session-" + session, displayUser,
                prompt, scoped, variables, knowledgeTags, pluginParameters, fileUrls, imageSources,
                modelId, incremental, thinking, thoughts, requestId, accessKeyId);
    }

    public Result execute(Invocation call, Consumer<String> chunks, Consumer<String> thoughtChunks) {
        if (TenantContext.require() != call.tenantId()) throw new SecurityException("租户上下文不一致");
        RLock lock = redis.getLock("aic4j:dashscope:attachment-lock:" + call.sessionId());
        try {
            if (!lock.tryLock(30, TimeUnit.SECONDS)) throw new MemoryConflictException("会话正在处理其他请求");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("等待会话锁时被中断", error);
        }
        try {
        AttachmentService.Bundle prior = loadAttachments(call.sessionId());
        AttachmentService.Bundle current = attachments.resolve(call.fileUrls(), call.imageSources());
        AttachmentService.Bundle combined = attachments.merge(prior, current);
        try (ModelCallContext context = ModelCallContext.open(chunks, thoughtChunks, call.enableThinking(), call.hasThoughts())) {
            context.setKnowledgeTagGroups(call.knowledgeTagGroups());
            context.setAttachments(combined.documents(), combined.images());
            context.setPluginParameters(call.pluginParameters());
            Map<String, Object> result = graph.chatCompatible(call.agentId(), call.sessionUserId(), call.sessionId(),
                    call.prompt(), call.libraryEntities(), call.promptVariables(), call.modelId(), call.displayUserId(), call.accessKeyId());
            bucket(call.sessionId()).expire(Duration.ofHours(1));
            saveAttachments(call.sessionId(), combined);
            return new Result(String.valueOf(result.get("response")), context.usage(), context.finishReason(), context.thoughts());
        }
        } finally { lock.unlock(); }
    }

    private RBucket<String> bucket(String session) {
        return redis.getBucket("aic4j:dashscope:session:" + session, StringCodec.INSTANCE);
    }

    /** 附件随授权会话加密存入 Redis，不进入图检查点或普通日志。 */
    private AttachmentService.Bundle loadAttachments(String session) {
        String stored = attachmentBucket(session).get();
        if (stored == null) return new AttachmentService.Bundle(List.of(), List.of());
        try { return json.readValue(cipher.decrypt(stored), AttachmentService.Bundle.class); }
        catch (Exception error) { throw new IllegalStateException("会话附件读取失败，请新建会话"); }
    }

    private void saveAttachments(String session, AttachmentService.Bundle bundle) {
        if (bundle.documents().isEmpty() && bundle.images().isEmpty()) return;
        try { attachmentBucket(session).set(cipher.encrypt(json.writeValueAsString(bundle)), 1, TimeUnit.HOURS); }
        catch (Exception error) { throw new IllegalStateException("无法保存会话附件"); }
    }

    private RBucket<String> attachmentBucket(String session) {
        return redis.getBucket("aic4j:dashscope:attachments:" + session, StringCodec.INSTANCE);
    }

    private List<String> stringList(JsonNode node, int maxItems, int maxLength, String name) {
        List<String> result = new ArrayList<String>();
        if (node.isMissingNode() || node.isNull()) return result;
        if (!node.isArray() || node.size() > maxItems) throw new IllegalArgumentException(name + " 格式或数量无效");
        long total = 0;
        for (JsonNode item : node) {
            if (!item.isTextual() || item.asText().isBlank() || item.asText().length() > maxLength)
                throw new IllegalArgumentException(name + " 中的内容格式或长度无效");
            total += item.asText().length();
            if (total > ("image_list".equals(name) ? 12L * 1024 * 1024 : 5L * 8192))
                throw new IllegalArgumentException(name + " 总长度超过限制");
            result.add(item.asText());
        }
        return result;
    }

    private Map<Long, List<List<String>>> knowledgeFilters(JsonNode tool, Agent agent) {
        Map<Long, List<List<String>>> result = new LinkedHashMap<Long, List<List<String>>>();
        if (tool.isMissingNode() || tool.isNull()) return result;
        if (!tool.isObject()) throw new IllegalArgumentException("知识检索工具参数必须是对象");
        supported(tool, Set.of("kb_search_configs"), KNOWLEDGE_TOOL);
        JsonNode configs = tool.path("kb_search_configs");
        if (configs.isMissingNode() || configs.isNull()) return result;
        if (!configs.isArray() || configs.isEmpty() || configs.size() > 30)
            throw new IllegalArgumentException("kb_search_configs 必须是非空数组");
        for (JsonNode config : configs) {
            if (!config.isObject()) throw new IllegalArgumentException("知识库过滤配置格式无效");
            supported(config, Set.of("id", "search_filters"), "kb_search_configs");
            long id = identifier(requiredText(config, "id", 19), "知识库 ID");
            if (agent.knowledgeId == null || agent.knowledgeId.longValue() != id || result.containsKey(id))
                throw new IllegalArgumentException("知识库未绑定或重复配置");
            result.put(id, KnowledgeTagFilter.searchFilters(config.path("search_filters")));
        }
        return result;
    }

    private void validateWorkspace(String workspace, long tenantId) {
        if (workspace == null || workspace.isBlank()) return;
        Tenant tenant = tenants.selectById(tenantId);
        if (!workspace.equals(String.valueOf(tenantId)) && (tenant == null || !workspace.equals(tenant.code)))
            throw new SecurityException("业务空间与接入凭据不一致");
    }

    private Map<String, String> promptVariables(JsonNode node) {
        Map<String, String> result = new LinkedHashMap<String, String>();
        if (node.isMissingNode() || node.isNull()) return result;
        if (!node.isObject() || node.size() > 10) throw new IllegalArgumentException("提示词变量格式无效");
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            if (!entry.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}") || !entry.getValue().isValueNode()
                    || entry.getValue().isNull() || entry.getValue().asText().length() > 2000)
                throw new IllegalArgumentException("提示词变量格式无效");
            result.put(entry.getKey(), entry.getValue().asText());
        }
        return result;
    }

    private long identifier(String value, String name) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException(name + "格式无效");
        try { return Long.parseLong(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException(name + "格式无效"); }
    }
    private String requiredText(JsonNode input, String key, int max) {
        JsonNode value = input.path(key);
        if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > max)
            throw new IllegalArgumentException(key + "不能为空且不能超过 " + max + " 字符");
        return value.asText();
    }
    private String optionalText(JsonNode input, String key, int max) {
        JsonNode value = input.path(key);
        if (value.isMissingNode() || value.isNull()) return null;
        return requiredText(input, key, max);
    }
    private boolean optionalBoolean(JsonNode input, String key, boolean fallback) {
        JsonNode value = input.path(key);
        if (value.isMissingNode() || value.isNull()) return fallback;
        if (!value.isBoolean()) throw new IllegalArgumentException(key + "须为布尔值");
        return value.asBoolean();
    }
    private String serialize(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception error) { throw new IllegalStateException("无法保存会话信息", error); }
    }
    private void supported(JsonNode node, Set<String> allowed, String parent) {
        if (!node.isObject()) return;
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) throw new IllegalArgumentException(parent + " 暂不支持参数：" + name);
        }
    }
}
