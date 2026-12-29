package com.aic4j.service.impl;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import com.aic4j.entity.Agent;
import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.AgentContextOptions;
import com.aic4j.entity.Prompt;
import com.aic4j.entity.ModelConfig;
import com.aic4j.security.TenantContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.graph.ContextNode;
import com.aic4j.graph.DebugNode;
import com.aic4j.graph.DplNode;
import com.aic4j.graph.DstNode;
import com.aic4j.graph.NlgNode;
import com.aic4j.graph.NluNode;
import com.aic4j.graph.SkillNode;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.AgentContextOptionsMapper;
import com.aic4j.mapper.PromptMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.aic4j.service.GraphService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.PermissionService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.EdgeAction;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.AgentStateFactory;
import org.bsc.langgraph4j.state.StateSnapshot;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

/** 构建一次 LangGraph4j 主图，用相同线程标识恢复多轮状态。 */
@Service
public class GraphServiceImpl implements GraphService {
    private final AgentMapper agents;
    private final AgentOptionsMapper options;
    private final AgentContextOptionsMapper contextOptions;
    private final PromptMapper prompts;
    private final ModelConfigMapper modelConfigs;
    private final CompiledGraph<AgentState> graph;
    private final CompiledGraph<AgentState> compatibleGraph;
    private final CompiledGraph<AgentState> debugGraph;
    private final RedisSaver saver;
    private final RedissonClient redis;
    private final KeyNamingStrategy keys;
    private final KeyNamingStrategy compatibleKeys;
    private final MemoryManagementService memory;
    private final PermissionService permissions;
    /** 以服务端凭据和发布版本划分外部会话，避免撤权后恢复旧证据。 */
    @org.springframework.beans.factory.annotation.Autowired
    private com.aic4j.service.RagGrantService ragGrants;
    private final Object[] locks = new Object[64];

    public GraphServiceImpl(
            AgentMapper agents,
            AgentOptionsMapper options,
            AgentContextOptionsMapper contextOptions,
            PromptMapper prompts,
            ModelConfigMapper modelConfigs,
            RedisSaver saver,
            RedissonClient redis,
            KeyNamingStrategy keys,
            NluNode nlu,
            DstNode dst,
            DplNode dpl,
            SkillNode skill,
            ContextNode context,
            NlgNode nlg,
            MemoryManagementService memory,
            PermissionService permissions)
            throws Exception {
        this.agents = agents;
        this.options = options;
        this.contextOptions = contextOptions;
        this.prompts = prompts;
        this.modelConfigs = modelConfigs;
        this.saver = saver;
        this.redis = redis;
        this.keys = keys;
        this.compatibleKeys = new CompatibleKeys(keys);
        this.memory = memory;
        this.permissions = permissions;
        for (int index = 0; index < locks.length; index++) locks[index] = new Object();
        StateGraph<AgentState> builder = createGraph(nlu, dst, dpl, skill, context, nlg, false);
        // compile 将图结构固定为可执行对象，并让每个节点状态交给 RedisSaver 保存。
        graph =
                builder.compile(
                        CompileConfig.builder()
                                .checkpointSaver(saver)
                                .releaseThread(false)
                                .build());
        // 会话授权在一小时后失效；检查点多保留一分钟，避免边界时间提前丢失状态。
        RedisSaver compatibleSaver = RedisSaver.builder().redissonClient(redis)
                .keyNamingStrategy(compatibleKeys).ttl(61, TimeUnit.MINUTES).build();
        compatibleGraph = createGraph(nlu, dst, dpl, skill, context, nlg, false).compile(
                CompileConfig.builder().checkpointSaver(compatibleSaver).releaseThread(false).build());
        StateGraph<AgentState> debugBuilder = createGraph(nlu, dst, dpl, skill, context, nlg, true);
        debugGraph =
                debugBuilder.compile(
                        CompileConfig.builder()
                                // RedisSaver 保存每一步的 State；中断点让调用在节点边界返回。
                                .checkpointSaver(saver)
                                .releaseThread(false)
                                .interruptBefore("nlu")
                                .interruptAfter("nlu", "dst", "dpl", "skill", "context")
                                .build());
    }

    /** 普通图与调试图共享节点和连线，仅调试图在节点边界中断。 */
    private StateGraph<AgentState> createGraph(
            NluNode nlu, DstNode dst, DplNode dpl, SkillNode skill, ContextNode context, NlgNode nlg, boolean debug)
            throws Exception {
        // StateGraph 贯穿整次调用共享 AgentState；节点返回字段增量，由框架合并。
        StateGraph<AgentState> builder = new StateGraph<AgentState>(new StateFactory());
        // 四个主流程之间增加技能选择节点；调试图记录每一步明细。
        builder.addNode("nlu", node_async(debugNode("nlu", nlu, debug)));
        builder.addNode("dst", node_async(debugNode("dst", dst, debug)));
        builder.addNode("dpl", node_async(debugNode("dpl", dpl, debug)));
        builder.addNode("skill", node_async(debugNode("skill", skill, debug)));
        builder.addNode("context", node_async(debugNode("context", context, debug)));
        builder.addNode("nlg", node_async(debugNode("nlg", nlg, debug)));
        // START 和 END 是虚拟边界节点；普通边表示固定的执行顺序。
        builder.addEdge(START, "nlu");
        builder.addEdge("nlu", "dst");
        builder.addEdge("dst", "dpl");
        builder.addEdge("dpl", "skill");
        // 技能可在 DPL 的基础上调整资源计划，再决定是否进入上下文分支。
        builder.addConditionalEdges(
                "skill",
                edge_async(new ContextRoute()),
                Map.of("CONTEXT", "context", "DIRECT", "nlg"));
        builder.addEdge("context", "nlg");
        builder.addEdge("nlg", END);
        return builder;
    }

    private NodeAction<AgentState> debugNode(
            String name, NodeAction<AgentState> node, boolean debug) {
        return debug ? new DebugNode(name, node) : node;
    }

    public Map<String, Object> chat(
            long agentId, String userKey, String sessionId, String message) {
        return chat(agentId, userKey, sessionId, message, Map.of());
    }

    public Map<String, Object> chat(
            long agentId,
            String userKey,
            String sessionId,
            String message,
            Map<String, String> memoryEntities) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, userKey);
    }

    public Map<String, Object> chatExternal(long agentId, String internalUserId, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools) {
        return executeChat(agentId, internalUserId, sessionId, message, memoryEntities, displayUserId,
                Map.of(), Map.of(), null, false, accessKeyId, skillCode, skillVersion, skillInput, confirmTools);
    }

    public Map<String, Object> chatWithSkill(long agentId, String userKey, String sessionId, String message,
            Map<String, String> memoryEntities, String skillCode, Map<String, Object> skillInput, boolean confirmTools) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, userKey,
                Map.of(), Map.of(), null, false, 0, skillCode, null, skillInput, confirmTools);
    }

    public Map<String, Object> chatCompatible(long agentId, String sessionUserId, String sessionId,
            String message, Map<String, String> libraryEntities, Map<String, String> promptVariables,
            String modelId, String displayUserId, long accessKeyId) {
        return executeChat(agentId, sessionUserId, sessionId, message, Map.of(), displayUserId,
                libraryEntities, promptVariables, modelId, true, accessKeyId, null, null, null, false);
    }

    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, displayUserId,
                Map.of(), Map.of(), null, false);
    }

    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            Map<String, String> libraryEntities, Map<String, String> promptVariables, String modelId,
            boolean compatible) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, displayUserId,
                libraryEntities, promptVariables, modelId, compatible, compatible ? -1 : 0, null, null, null, false);
    }

    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            Map<String, String> libraryEntities, Map<String, String> promptVariables, String modelId,
            boolean compatible, long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools) {
        validate(userKey, sessionId);
        if (skillVersion != null && !skillVersion.isBlank() && (skillCode == null || skillCode.isBlank()))
            throw new IllegalArgumentException("指定技能版本时必须同时指定技能编码");
        Map<String, Object> input = prepareInput(agentId, userKey, message, memoryEntities, displayUserId,
                libraryEntities, promptVariables, modelId);
        input.put("skillAccessKeyId", accessKeyId);
        input.put("requestedSkillCode", skillCode == null ? "" : skillCode);
        input.put("requestedSkillVersion", skillVersion == null ? "" : skillVersion);
        input.put("skillInput", skillInput == null ? Map.of() : skillInput);
        input.put("skillToolsConfirmed", confirmTools);
        long knowledgeScope = ((Number) input.get("knowledgeId")).longValue();
        String scope = accessKeyId > 0 && knowledgeScope > 0 ? ragGrants.scope(accessKeyId, knowledgeScope) : "";
        String threadId = threadId(agentId, userKey, sessionId) + (scope.isEmpty() ? "" : ":rag:" + scope);
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            // 跨实例串行执行同一会话，避免并发覆盖检查点或绕过实体绑定校验。
            RLock sessionLock = lockSession(threadId);
            try {
            CompiledGraph<AgentState> activeGraph = compatible ? compatibleGraph : graph;
            KeyNamingStrategy activeKeys = compatible ? compatibleKeys : keys;
            verifySessionEntities(threadId, input, activeGraph, activeKeys);
            AgentState state =
                    activeGraph.invoke(input, config(threadId))
                            .orElseThrow(
                                    new java.util.function.Supplier<IllegalStateException>() {
                                        public IllegalStateException get() {
                                            return new IllegalStateException("图未返回结果");
                                        }
                                    });
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            // 长请求期间可能发生撤权，响应写出前再次验证范围。
            if (!scope.isEmpty() && !scope.equals(ragGrants.scope(accessKeyId, knowledgeScope)))
                throw new SecurityException("知识授权范围已更新，请重新发起请求");
            result.put("threadId", threadId);
            result.put("response", state.data().get("response"));
            result.put("nlu", state.data().get("nlu"));
            result.put("dst", state.data().get("dst"));
            result.put("dpl", state.data().get("dpl"));
            result.put("skill", state.data().getOrDefault("skill", Map.of()));
            result.put("evidence", state.data().get("evidence"));
            result.put("memories", state.data().get("memories"));
            result.put("retrievalNotice", state.data().get("retrievalNotice"));
            result.put("retrieval", state.data().get("retrieval"));
            result.put("nlg", state.data().get("nlg"));
            ConsoleIdentity operator = ConsoleContext.optional();
            // 控制台对话不能借图流程绕过长期记忆写权限；第三方继续按智能体挂载和凭据控制。
            if (operator != null && !permissions.effective(operator).contains("tenant.memory.write")) {
                result.put("memoryWrite", Map.of("status", "NO_PERMISSION", "tasks", List.of(), "message", "当前账号没有长期记忆写入权限"));
                return result;
            }
            try {
                List<Map<String, Object>> memoryTasks = memory.enqueue(
                        agentId,
                        userKey,
                        sessionId,
                        message,
                        (Map<String, String>) input.get("memoryEntities"),
                        previousUserMessages(state.data().get("history")));
                result.put("memoryWrite", Map.of("status", memoryTasks.isEmpty() ? "NOT_QUEUED" : "QUEUED", "tasks", memoryTasks));
            } catch (RuntimeException error) {
                result.put("memoryTaskError", "记忆抽取任务创建失败，请检查服务日志");
                result.put("memoryWrite", Map.of("status", "FAILED", "tasks", List.of(), "message", "记忆抽取任务创建失败"));
            }
            return result;
            } finally {
                try { if (compatible) expireCompatibleIndexes(threadId); }
                finally { sessionLock.unlock(); }
            }
        }
    }

    /** 已开始的会话不能切换记忆实体，避免短期历史与另一实体的长期记忆混用。 */
    private void verifySessionEntities(String threadId, Map<String, Object> input,
            CompiledGraph<AgentState> activeGraph, KeyNamingStrategy activeKeys) {
        Optional<StateSnapshot<AgentState>> previous = ownedSession(threadId, (String) input.get("userKey"), activeGraph, activeKeys);
        if (previous.isEmpty()) return;
        Map<String, Object> saved = previous.get().state().data();
        Object priorBindings = saved.get("entityBindings");
        if (priorBindings != null) {
            if (!priorBindings.equals(input.get("entityBindings")))
                throw new MemoryConflictException("当前会话的记忆挂载实体已变化，请新建会话后再继续");
        } else {
            // 兼容升级前的检查点；旧状态没有绑定摘要时按原始实体字段保守校验。
            Object priorEntities = saved.get("memoryEntities");
            if (priorEntities == null) priorEntities = Map.of();
            if (!priorEntities.equals(input.get("memoryEntities")))
                throw new MemoryConflictException("当前会话的记忆实体已变化，请新建会话后再继续");
        }
    }

    /** 旧会话标识可能因分隔符产生歧义，读取或删除检查点前必须核对所属实体。 */
    private Optional<StateSnapshot<AgentState>> ownedSession(String threadId, String userKey) {
        return ownedSession(threadId, userKey, graph, keys);
    }

    private Optional<StateSnapshot<AgentState>> ownedSession(String threadId, String userKey,
            CompiledGraph<AgentState> activeGraph, KeyNamingStrategy activeKeys) {
        RBucket<String> threadName = redis.getBucket(activeKeys.threadNameKey(threadId), StringCodec.INSTANCE);
        if (!threadName.isExists()) return Optional.empty();
        Optional<StateSnapshot<AgentState>> previous = activeGraph.stateOf(config(threadId));
        if (previous.isEmpty()) throw new MemoryConflictException("会话状态无法核验，请新建会话");
        if (!userKey.equals(previous.get().state().data().get("userKey")))
            throw new MemoryConflictException("会话不属于当前实体，请新建会话");
        return previous;
    }

    /** 框架为检查点设置 TTL；补充同一线程的索引和元数据过期时间。 */
    private void expireCompatibleIndexes(String threadId) {
        String stored = (String) redis.getBucket(compatibleKeys.threadNameKey(threadId), StringCodec.INSTANCE).get();
        if (stored == null) return;
        redis.getBucket(compatibleKeys.threadKey(stored), StringCodec.INSTANCE).expire(Duration.ofMinutes(61));
        redis.getBucket(compatibleKeys.checkpointsKey(stored), StringCodec.INSTANCE).expire(Duration.ofMinutes(61));
    }

    /** 防止百炼兼容调用与既有会话共享检查点键。 */
    private static final class CompatibleKeys implements KeyNamingStrategy {
        private final KeyNamingStrategy delegate;
        private CompatibleKeys(KeyNamingStrategy delegate) { this.delegate = delegate; }
        private String name(String value) { return "dashscope-" + value; }
        public String threadKey(String id) { return delegate.threadKey(name(id)); }
        public String threadNameKey(String id) { return delegate.threadNameKey(name(id)); }
        public String checkpointKey(String id) { return delegate.checkpointKey(name(id)); }
        public String checkpointsKey(String id) { return delegate.checkpointsKey(name(id)); }
        public String keyPrefix() { return delegate.keyPrefix() + "dashscope-"; }
    }

    /** 共享正常对话的参数校验和智能体配置，不重复实现业务逻辑。 */
    private Map<String, Object> prepareInput(
            long agentId, String userKey, String message, Map<String, String> memoryEntities) {
        return prepareInput(agentId, userKey, message, memoryEntities, userKey);
    }

    private Map<String, Object> prepareInput(long agentId, String userKey, String message,
            Map<String, String> memoryEntities, String displayUserId) {
        return prepareInput(agentId, userKey, message, memoryEntities, displayUserId, Map.of(), Map.of(), null);
    }

    private Map<String, Object> prepareInput(long agentId, String userKey, String message,
            Map<String, String> memoryEntities, String displayUserId, Map<String, String> libraryEntities,
            Map<String, String> promptVariables, String modelId) {
        Map<String, String> normalizedEntities = new LinkedHashMap<String, String>();
        if (memoryEntities != null) {
            if (memoryEntities.size() > 30) throw new IllegalArgumentException("记忆实体字段不能超过 30 个");
            for (Map.Entry<String, String> entry : memoryEntities.entrySet()) {
                if (entry.getKey() == null
                        || !entry.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}")
                        || entry.getValue() == null
                        || entry.getValue().isBlank()
                        || entry.getValue().length() > 120)
                    throw new IllegalArgumentException("记忆实体字段或标识格式无效");
                if (entry.getKey().startsWith("aic4jLibrary_"))
                    throw new IllegalArgumentException("记忆实体字段不能使用系统保留前缀");
                MemoryEntityId.require(entry.getValue());
                // 内置身份字段不能覆盖当前用户；其他字段仍按挂载配置处理。
                if (("userId".equals(entry.getKey()) || "external_user_id".equals(entry.getKey()))
                        && !userKey.equals(entry.getValue()))
                    throw new IllegalArgumentException("记忆用户标识必须与当前用户一致");
                normalizedEntities.put(entry.getKey(), entry.getValue());
            }
        }
        if (message == null || message.isBlank() || message.length() > 8000)
            throw new IllegalArgumentException("消息长度应为 1 至 8000 字符");
        Agent agent = agents.selectById(agentId);
        if (agent == null) throw new IllegalArgumentException("智能体不存在");
        if (libraryEntities != null) {
            if (libraryEntities.size() > 30) throw new IllegalArgumentException("记忆库数量不能超过 30");
            for (Map.Entry<String, String> entry : libraryEntities.entrySet()) {
                if (!entry.getKey().matches("[0-9]{1,19}") || entry.getValue() == null
                        || entry.getValue().length() > 120) throw new IllegalArgumentException("记忆库实体绑定无效");
                normalizedEntities.put("aic4jLibrary_" + entry.getKey(), entry.getValue());
            }
        }
        Prompt prompt = agent.promptId == null ? null : prompts.selectById(agent.promptId);
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        AgentOptions setting = options.selectById(agentId);
        AgentContextOptions contextSetting = contextOptions.selectById(agentId);
        input.put(
                "historyTurns",
                setting == null || setting.historyTurns == null ? 6 : setting.historyTurns);
        input.put("historyArchiveEnabled", contextSetting != null && Boolean.TRUE.equals(contextSetting.archiveEnabled));
        input.put("message", message);
        input.put("userKey", userKey);
        input.put("agentId", agentId);
        List<Map<String, Object>> mounted = memory.mounts(agentId);
        input.put("hasMemoryMounts", !mounted.isEmpty());
        input.put("memoryEntities", normalizedEntities);
        input.put("entityBindings", entityBindings(agent, userKey, normalizedEntities, mounted));
        input.put("provider", agent.provider);
        input.put("model", agent.model);
        if (modelId != null && !modelId.isBlank()) {
            List<ModelConfig> matching = new ArrayList<ModelConfig>();
            for (ModelConfig candidate : modelConfigs.selectList(new QueryWrapper<ModelConfig>().eq("model", modelId)))
                if (modelId.equals(candidate.model)) matching.add(candidate);
            if (matching.size() != 1) throw new IllegalArgumentException("模型不存在或名称不唯一");
            input.put("provider", matching.get(0).provider); input.put("model", matching.get(0).model);
        }
        input.put("knowledgeId", agent.knowledgeId == null ? 0 : agent.knowledgeId);
        input.put("memoryLibraryId", agent.memoryLibraryId == null ? 0 : agent.memoryLibraryId);
        String systemPrompt = prompt == null ? "你是一个严谨的 AI 助手。" : prompt.content;
        if (promptVariables != null) {
            if (promptVariables.size() > 10) throw new IllegalArgumentException("提示词变量不能超过 10 个");
            for (Map.Entry<String, String> entry : promptVariables.entrySet()) {
                if (!entry.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}") || entry.getValue() == null
                        || entry.getValue().length() > 2000 || List.of("user_key", "message").contains(entry.getKey()))
                    throw new IllegalArgumentException("提示词变量格式无效");
                systemPrompt = systemPrompt.replace("{{" + entry.getKey() + "}}", entry.getValue());
            }
        }
        // 模板变量只替换已声明的用户标识和本轮输入。
        systemPrompt =
                systemPrompt.replace("{{user_key}}", displayUserId).replace("{{message}}", message);
        input.put("systemPrompt", systemPrompt);
        return input;
    }

    /** 将挂载库与实际实体组成稳定的会话绑定，不在日志中输出实体内容。 */
    private Map<String, String> entityBindings(Agent agent, String userKey, Map<String, String> entities,
            List<Map<String, Object>> mounted) {
        Map<String, String> result = new TreeMap<String, String>();
        for (Map<String, Object> mount : mounted) {
            String field = String.valueOf(mount.getOrDefault("entityIdField", ""));
            String entity;
            String specific = "aic4jLibrary_" + mount.get("libraryId");
            if (entities.containsKey(specific)) entity = entities.get(specific);
            else if (field.isEmpty() || "external_user_id".equals(field)) entity = entities.getOrDefault("external_user_id", userKey);
            else if ("userId".equals(field)) entity = entities.getOrDefault("userId", userKey);
            else entity = entities.get(field);
            result.put(String.valueOf(mount.get("libraryId")), entity == null ? "" : entity);
        }
        if (mounted.isEmpty() && agent.memoryLibraryId != null) {
            String specific = "aic4jLibrary_" + agent.memoryLibraryId;
            result.put(String.valueOf(agent.memoryLibraryId), entities.containsKey(specific)
                    ? entities.get(specific) : entities.getOrDefault("external_user_id", userKey));
        }
        return result;
    }

    private List<String> previousUserMessages(Object rawHistory) {
        List<String> result = new ArrayList<String>();
        if (!(rawHistory instanceof List<?>)) return result;
        List<?> history = (List<?>) rawHistory;
        boolean skippedCurrent = false;
        for (int index = history.size() - 1; index >= 0 && result.size() < 3; index--) {
            Object raw = history.get(index);
            if (!(raw instanceof Map<?, ?>)) continue;
            Map<?, ?> item = (Map<?, ?>) raw;
            if (!"user".equals(item.get("role"))) continue;
            if (!skippedCurrent) {
                skippedCurrent = true;
                continue;
            }
            Object content = item.get("content");
            if (content instanceof String
                    && !((String) content).isBlank()
                    && ((String) content).length() <= 4000) result.add(0, (String) content);
        }
        return result;
    }

    /** 调试使用单独线程，不写入正常会话，也不创建长期记忆抽取任务。 */
    public Map<String, Object> startDebug(
            long agentId, String userId, String message, Map<String, String> memoryEntities) {
        validate(userId, "debug");
        Map<String, Object> input = prepareInput(agentId, userId, message, memoryEntities);
        input.put("debugMode", true);
        String runId = UUID.randomUUID().toString().replace("-", "");
        String thread = debugThread(runId);
        synchronized (locks[Math.floorMod(thread.hashCode(), locks.length)]) {
            debugGraph.invoke(input, config(thread));
            return debugView(runId, snapshot(thread));
        }
    }

    /** 读取 Redis 检查点，返回当前暂停节点和已经记录的执行明细。 */
    public Map<String, Object> debugState(String runId) {
        String thread = debugThread(runId);
        synchronized (locks[Math.floorMod(thread.hashCode(), locks.length)]) {
            return debugView(runId, snapshot(thread));
        }
    }

    /** 仅从当前检查点恢复一次；检查点不匹配时拒绝重复或过期操作。 */
    public Map<String, Object> debugStep(String runId, String checkpointId) {
        String thread = debugThread(runId);
        synchronized (locks[Math.floorMod(thread.hashCode(), locks.length)]) {
            StateSnapshot<AgentState> current = snapshot(thread);
            String actual = current.config().checkPointId().orElse("");
            if (checkpointId == null || !checkpointId.equals(actual))
                throw new IllegalArgumentException("调试状态已变化，请刷新后重试");
            if (END.equals(current.next())) throw new IllegalArgumentException("调试已经完成");
            debugGraph.invoke(GraphInput.resume(), config(thread));
            return debugView(runId, snapshot(thread));
        }
    }

    /** 清理当前调试运行独立使用的 Redis 检查点，不影响普通对话会话。 */
    public void stopDebug(String runId) {
        String thread = debugThread(runId);
        synchronized (locks[Math.floorMod(thread.hashCode(), locks.length)]) {
            RBucket<String> threadName =
                    redis.getBucket(keys.threadNameKey(thread), StringCodec.INSTANCE);
            String storedId = threadName.get();
            if (storedId != null) {
                saver.cleanupThread(storedId);
                threadName.delete();
            }
        }
    }

    private String debugThread(String runId) {
        if (runId == null || !runId.matches("[0-9a-f]{32}"))
            throw new IllegalArgumentException("调试标识无效");
        long tenant = TenantContext.require();
        return tenant == 1 ? "debug-" + runId : "tenant-" + tenant + "-debug-" + runId;
    }

    private StateSnapshot<AgentState> snapshot(String thread) {
        Optional<StateSnapshot<AgentState>> value = debugGraph.stateOf(config(thread));
        if (value.isEmpty()) throw new IllegalArgumentException("调试记录不存在或已停止");
        return value.get();
    }

    /** 将 LangGraph4j 检查点转换成前端调试面板可读取的结构。 */
    private Map<String, Object> debugView(String runId, StateSnapshot<AgentState> snapshot) {
        Map<String, Object> state = snapshot.state().data();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("runId", runId);
        result.put("status", END.equals(snapshot.next()) ? "COMPLETED" : "PAUSED");
        result.put("node", snapshot.node());
        result.put("nextNode", snapshot.next());
        result.put("checkpointId", snapshot.config().checkPointId().orElse(""));
        result.put("agentId", state.get("agentId"));
        result.put("userId", state.get("userKey"));
        result.put("message", state.get("message"));
        result.put("response", state.get("response"));
        result.put("trace", state.getOrDefault("debugTrace", List.of()));
        return result;
    }

    public List<Map<String, Object>> history(long agentId, String userKey, String sessionId) {
        validate(userKey, sessionId);
        if (agents.selectById(agentId) == null) throw new IllegalArgumentException("智能体不存在或无权访问");
        String threadId = threadId(agentId, userKey, sessionId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            RLock sessionLock = lockSession(threadId);
            try {
                ownedSession(threadId, userKey);
                for (StateSnapshot<AgentState> snapshot : graph.getStateHistory(config(threadId))) {
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("node", snapshot.node());
                    item.put("next", snapshot.next());
                    item.put("checkpointId", snapshot.config().checkPointId().orElse(""));
                    item.put("state", snapshot.state().data());
                    result.add(item);
                }
            } finally { sessionLock.unlock(); }
        }
        return result;
    }

    public void clearHistory(long agentId, String userKey, String sessionId) {
        validate(userKey, sessionId);
        if (agents.selectById(agentId) == null) throw new IllegalArgumentException("智能体不存在或无权访问");
        String threadId = threadId(agentId, userKey, sessionId);
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            RLock sessionLock = lockSession(threadId);
            try {
                ownedSession(threadId, userKey);
                // RedisSaver 将外部 threadId 映射到内部线程 ID，再用内部 ID 保存各检查点。
                RBucket<String> threadName =
                        redis.getBucket(keys.threadNameKey(threadId), StringCodec.INSTANCE);
                String storedId = threadName.get();
                if (storedId != null) {
                    saver.cleanupThread(storedId);
                    threadName.delete();
                }
            } finally { sessionLock.unlock(); }
        }
    }

    /** 会话历史读取与清理也使用同一把分布式锁，防止校验后被并发替换。 */
    private RLock lockSession(String threadId) {
        RLock sessionLock = redis.getLock("aic4j:chat-lock:" + threadId);
        try {
            if (!sessionLock.tryLock(30, TimeUnit.SECONDS))
                throw new MemoryConflictException("该会话正在处理其他请求，请稍后重试");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待会话处理时被中断", error);
        }
        return sessionLock;
    }

    private RunnableConfig config(String threadId) {
        return RunnableConfig.builder().threadId(threadId).build();
    }

    private void validate(String userKey, String sessionId) {
        MemoryEntityId.require(userKey);
        if (sessionId == null
                || sessionId.isBlank()
                || sessionId.length() > 120)
            throw new IllegalArgumentException("用户标识和会话标识不能为空且不能超过 120 字符");
    }

    private String threadId(long agentId, String userKey, String sessionId) {
        try {
            long tenant = TenantContext.require();
            String identity = agentId + "\n" + userKey + "\n" + sessionId;
            if (tenant != 1) identity = tenant + "\n" + identity;
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(identity.getBytes(StandardCharsets.UTF_8));
            return "agent-" + agentId + "-" + HexFormat.of().formatHex(hash);
        } catch (Exception error) {
            throw new IllegalStateException("无法生成会话标识", error);
        }
    }

    /** 显式工厂便于阅读图状态的创建方式。 */
    private static class StateFactory implements AgentStateFactory<AgentState> {
        public AgentState apply(Map<String, Object> state) {
            return new AgentState(state);
        }
    }

    /** 条件边只读取计划，具体的知识查询由上下文节点执行。 */
    private static class ContextRoute implements EdgeAction<AgentState> {
        public String apply(AgentState state) {
            return state.<String>value("route").orElse("DIRECT");
        }
    }
}
