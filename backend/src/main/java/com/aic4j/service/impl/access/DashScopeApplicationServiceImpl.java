package com.aic4j.service.impl.access;

import com.aic4j.service.impl.memory.MemoryEntityId;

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
import com.aic4j.service.GraphTurn;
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

/**
 * 接收百炼应用协议兼容请求，认证第三方身份并转换成 LangGraph4j 图调用。
 * Redis 会话绑定租户、智能体、接入方和各记忆库实体；附件单独加密缓存，不写入图检查点。
 */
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

    /**
     * 注入第三方认证、实体隔离、图执行、会话缓存和附件等依赖。
     * @param keys 第三方接入凭据管理服务。
     * @param tokens 第三方用户令牌管理与认证服务。
     * @param subjects 第三方实体命名空间管理服务。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param mounts 智能体记忆库挂载表，保存访问权限和实体标识配置对应的数据访问接口。
     * @param tenants 租户主数据，停用时保留原有数据对应的数据访问接口。
     * @param graph LangGraph4j 图对话服务
     * @param redis 会话、附件缓存及分布式锁客户端
     * @param json 处理 JSON 序列化和解析的工具。
     * @param attachments 会话附件解析与读取服务。
     * @param cipher 加密和解密受保护配置或任务载荷的组件。
     * @param plugins 智能体外部工具配置与调用服务。
     */
    public DashScopeApplicationServiceImpl(AccessKeyService keys, UserTokenService tokens,
            ExternalSubjectService subjects, AgentMapper agents, MemoryMountMapper mounts,
            TenantMapper tenants, GraphService graph, RedissonClient redis, ObjectMapper json,
            AttachmentService attachments, SecretCipher cipher, AgentPluginService plugins) {
        this.keys = keys; this.tokens = tokens; this.subjects = subjects; this.agents = agents;
        this.mounts = mounts; this.tenants = tenants; this.graph = graph; this.redis = redis; this.json = json;
        this.attachments = attachments; this.cipher = cipher; this.plugins = plugins;
    }

    /**
     * 认证接入凭据或终端用户令牌，校验应用、工作空间、请求字段和资源绑定，生成图调用参数。
     * 各记忆实体先映射到接入方自己的内部命名空间；已有会话必须与租户、接入范围及实体绑定一致，
     * 校验通过后才创建实体映射，从而避免复用其他接入方或其他实体的历史会话。
     *
     * @param appId 兼容接口中的应用标识，对应本平台智能体标识
     * @param authorization 接入凭据或终端用户令牌
     * @param workspace 可选的租户标识或租户编码
     * @param body 包含 input、parameters 及可选业务参数的请求
     * @return 已校验的调用参数，包括会话、隔离实体、模型、附件和工具确认范围
     * @throws SecurityException 身份、工作空间或终端用户与请求的实体不一致时抛出
     * @throws MemoryConflictException 已有会话与当前接入范围或实体绑定不一致时抛出
     */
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

        JsonNode parameters = body.path("parameters");
        if (!parameters.isMissingNode() && !parameters.isNull() && !parameters.isObject())
            throw new IllegalArgumentException("parameters 必须是对象");
        supported(parameters, Set.of("incremental_output", "enable_thinking", "has_thoughts", "model_id",
                "aic4j_confirm_tools", "aic4j_confirmed_tool_ids", "aic4j_confirmation"), "parameters");
        // 兼容接口的确认请求仍需原会话及同一授权主体，不能携带新附件覆盖已确认的参数。
        GraphTurn.Decision decision = null;
        if (parameters.hasNonNull("aic4j_confirmation")) {
            JsonNode confirmation = parameters.path("aic4j_confirmation");
            if (!confirmation.isObject() || !input.hasNonNull("session_id")
                    || input.has("file_list") || input.has("image_list"))
                throw new IllegalArgumentException("确认操作需提供原会话且不能新增附件");
            supported(confirmation, Set.of("checkpointId", "token", "approved"), "aic4j_confirmation");
            if (confirmation.isEmpty()) decision = new GraphTurn.Decision(null, null, null);
            else {
                if (!confirmation.path("approved").isBoolean()) throw new IllegalArgumentException("请选择确认或取消");
                decision = new GraphTurn.Decision(requiredText(confirmation, "checkpointId", 128),
                        requiredText(confirmation, "token", 128), confirmation.path("approved").asBoolean());
            }
        }
        String prompt = decision == null ? requiredText(input, "prompt", 8000) : "";
        boolean incremental = optionalBoolean(parameters, "incremental_output", false);
        Boolean thinking = parameters.hasNonNull("enable_thinking")
                ? Boolean.valueOf(optionalBoolean(parameters, "enable_thinking", false)) : null;
        boolean thoughts = optionalBoolean(parameters, "has_thoughts", false);
        String modelId = optionalText(parameters, "model_id", 120);
        // 自有扩展字段：兼容接口的调用方可明确确认本次外部工具范围。
        boolean confirmTools = optionalBoolean(parameters, "aic4j_confirm_tools", false);
        List<String> confirmedToolIds = parameters.hasNonNull("aic4j_confirmed_tool_ids")
                ? stringList(parameters.path("aic4j_confirmed_tool_ids"), 20, 64, "aic4j_confirmed_tool_ids") : null;
        List<String> fileUrls = stringList(input.path("file_list"), 5, 8192, "file_list");
        List<String> imageSources = stringList(input.path("image_list"), 10, 12 * 1024 * 1024, "image_list");
        Agent agent = agents.selectById(agentId);
        if (agent == null) throw new SecurityException("应用不存在或无权访问");
        if (modelId != null && !modelId.isBlank() && !modelId.equals(agent.model))
            throw new SecurityException("该应用只允许使用已绑定的模型");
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
        Map<String, JsonNode> pluginParameters = plugins.validateParameters(agentId, accessKeyId, tools);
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
                modelId, incremental, thinking, thoughts, requestId, accessKeyId, confirmTools, confirmedToolIds, decision);
    }

    /**
     * 在会话锁内合并历史附件与本轮附件，建立线程级模型调用上下文并执行兼容图对话。
     * 成功后延长会话有效期、加密保存附件，关闭上下文并释放锁。
     *
     * @param call prepare 返回的已认证调用参数
     * @param chunks 可选的回答流式片段接收器
     * @param thoughtChunks 可选的思考过程流式片段接收器
     * @return 模型回答、实际用量、结束原因和可选思考过程
     */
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
            Map<String, Object> result = call.decision() != null
                    ? graph.run(new GraphTurn(call.agentId(), call.sessionUserId(), call.sessionId(), null, Map.of(),
                            call.displayUserId(), call.libraryEntities(), call.promptVariables(), call.modelId(), true,
                            call.accessKeyId(), null, null, null, null, call.decision(), false))
                    : graph.chatCompatible(call.agentId(), call.sessionUserId(), call.sessionId(),
                    call.prompt(), call.libraryEntities(), call.promptVariables(), call.modelId(), call.displayUserId(),
                    call.accessKeyId(), call.confirmTools(), call.confirmedToolIds());
            bucket(call.sessionId()).expire(Duration.ofHours(1));
            saveAttachments(call.sessionId(), combined);
            return new Result(String.valueOf(result.getOrDefault("response", "当前会话没有待确认操作")),
                    context.usage(), context.finishReason(), context.thoughts(), result.get("confirmation"));
        }
        } finally { lock.unlock(); }
    }

    /**
     * 获取保存兼容会话归属信息的 Redis 字符串桶。
     *
     * @param session 兼容接口会话标识
     * @return 对应会话归属信息的 Redis 桶
     */
    private RBucket<String> bucket(String session) {
        return redis.getBucket("aic4j:dashscope:session:" + session, StringCodec.INSTANCE);
    }

    /**
     * 读取并解密兼容会话中此前保存的附件；尚无附件时返回空集合。
     *
     * @param session 已核验归属的会话标识
     * @return 文档和图片附件包
     * @throws IllegalStateException 附件无法解密或解析时抛出
     */
    private AttachmentService.Bundle loadAttachments(String session) {
        String stored = attachmentBucket(session).get();
        if (stored == null) return new AttachmentService.Bundle(List.of(), List.of());
        try { return json.readValue(cipher.decrypt(stored), AttachmentService.Bundle.class); }
        catch (Exception error) { throw new IllegalStateException("会话附件读取失败，请新建会话"); }
    }

    /**
     * 将非空附件包序列化、加密后写入会话专用 Redis 键，保留一小时。
     *
     * @param session 已核验归属的会话标识
     * @param bundle 本次调用合并后的文档和图片附件
     */
    private void saveAttachments(String session, AttachmentService.Bundle bundle) {
        if (bundle.documents().isEmpty() && bundle.images().isEmpty()) return;
        try { attachmentBucket(session).set(cipher.encrypt(json.writeValueAsString(bundle)), 1, TimeUnit.HOURS); }
        catch (Exception error) { throw new IllegalStateException("无法保存会话附件"); }
    }

    /**
     * 获取保存加密附件的会话专用 Redis 桶。
     *
     * @param session 兼容接口会话标识
     * @return 对应会话附件的 Redis 桶
     */
    private RBucket<String> attachmentBucket(String session) {
        return redis.getBucket("aic4j:dashscope:attachments:" + session, StringCodec.INSTANCE);
    }

    /**
     * 解析文件或图片来源列表，校验数组类型、单项长度、总长度及条目数量。
     * 缺少该字段时返回空列表。
     *
     * @param node 请求中的列表节点
     * @param maxItems 最大条目数
     * @param maxLength 每项最大字符数
     * @param name 参数名称，用于区分图片总长度限制并生成错误提示
     * @return 按请求顺序排列的非空字符串列表
     */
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

    /**
     * 解析兼容接口的知识库标签过滤条件，检查指定知识库已绑定当前智能体且没有重复配置。
     *
     * @param tool 知识检索工具参数节点
     * @param agent 当前智能体配置
     * @return 知识库标识到标签过滤分组的映射
     */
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

    /**
     * 若请求提供工作空间，则要求其与已认证租户的数字标识或编码一致。
     *
     * @param workspace 可选的兼容工作空间标识
     * @param tenantId 已认证接入凭据所属租户标识
     * @throws SecurityException 工作空间与租户不一致时抛出
     */
    private void validateWorkspace(String workspace, long tenantId) {
        if (workspace == null || workspace.isBlank()) return;
        Tenant tenant = tenants.selectById(tenantId);
        if (!workspace.equals(String.valueOf(tenantId)) && (tenant == null || !workspace.equals(tenant.code)))
            throw new SecurityException("业务空间与接入凭据不一致");
    }

    /**
     * 解析用户提示词变量，校验字段名、数量及值长度；缺失时返回空映射。
     *
     * @param node user_prompt_params JSON 节点
     * @return 变量名称到字符串值的映射
     */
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

    /**
     * 将十进制正整数字符串转换为 long，并拒绝格式错误或数值溢出的标识。
     *
     * @param value 待转换的标识文本
     * @param name 标识名称，用于错误提示
     * @return 转换后的正整数标识
     */
    private long identifier(String value, String name) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException(name + "格式无效");
        try { return Long.parseLong(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException(name + "格式无效"); }
    }
    /**
     * 读取必填文本字段，拒绝非文本、空白或超长值。
     *
     * @param input 请求 JSON 对象
     * @param key 字段名称
     * @param max 最大字符数
     * @return 请求中的原始文本
     */
    private String requiredText(JsonNode input, String key, int max) {
        JsonNode value = input.path(key);
        if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > max)
            throw new IllegalArgumentException(key + "不能为空且不能超过 " + max + " 字符");
        return value.asText();
    }
    /**
     * 读取可选文本字段；缺失或 null 时返回 null，提供时按必填文本规则校验。
     *
     * @param input 请求 JSON 对象
     * @param key 字段名称
     * @param max 最大字符数
     * @return 请求中的文本或 null
     */
    private String optionalText(JsonNode input, String key, int max) {
        JsonNode value = input.path(key);
        if (value.isMissingNode() || value.isNull()) return null;
        return requiredText(input, key, max);
    }
    /**
     * 读取可选布尔字段；未提供时使用默认值，提供非布尔值时拒绝。
     *
     * @param input 请求 JSON 对象
     * @param key 字段名称
     * @param fallback 未提供字段时的默认值
     * @return 请求值或默认值
     */
    private boolean optionalBoolean(JsonNode input, String key, boolean fallback) {
        JsonNode value = input.path(key);
        if (value.isMissingNode() || value.isNull()) return fallback;
        if (!value.isBoolean()) throw new IllegalArgumentException(key + "须为布尔值");
        return value.asBoolean();
    }
    /**
     * 将会话归属数据序列化为 JSON，用于后续请求比对。
     *
     * @param value 待序列化的归属信息
     * @return JSON 文本
     */
    private String serialize(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception error) { throw new IllegalStateException("无法保存会话信息", error); }
    }
    /**
     * 检查对象中是否包含当前兼容接口不支持的参数，存在时明确拒绝。
     *
     * @param node 待检查的 JSON 对象；非对象时不检查字段
     * @param allowed 允许的字段名称集合
     * @param parent 所属参数名称，用于错误提示
     */
    private void supported(JsonNode node, Set<String> allowed, String parent) {
        if (!node.isObject()) return;
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) throw new IllegalArgumentException(parent + " 暂不支持参数：" + name);
        }
    }
}
