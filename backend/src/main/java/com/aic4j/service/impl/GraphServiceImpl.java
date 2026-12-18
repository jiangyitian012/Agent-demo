package com.aic4j.service.impl;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import com.aic4j.entity.Agent;
import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.Prompt;
import com.aic4j.graph.ContextNode;
import com.aic4j.graph.DebugNode;
import com.aic4j.graph.DplNode;
import com.aic4j.graph.DstNode;
import com.aic4j.graph.NlgNode;
import com.aic4j.graph.NluNode;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.PromptMapper;
import com.aic4j.service.GraphService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.MemoryConflictException;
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
    private final PromptMapper prompts;
    private final CompiledGraph<AgentState> graph;
    private final CompiledGraph<AgentState> debugGraph;
    private final RedisSaver saver;
    private final RedissonClient redis;
    private final KeyNamingStrategy keys;
    private final MemoryManagementService memory;
    private final Object[] locks = new Object[64];

    public GraphServiceImpl(
            AgentMapper agents,
            AgentOptionsMapper options,
            PromptMapper prompts,
            RedisSaver saver,
            RedissonClient redis,
            KeyNamingStrategy keys,
            NluNode nlu,
            DstNode dst,
            DplNode dpl,
            ContextNode context,
            NlgNode nlg,
            MemoryManagementService memory)
            throws Exception {
        this.agents = agents;
        this.options = options;
        this.prompts = prompts;
        this.saver = saver;
        this.redis = redis;
        this.keys = keys;
        this.memory = memory;
        for (int index = 0; index < locks.length; index++) locks[index] = new Object();
        StateGraph<AgentState> builder = createGraph(nlu, dst, dpl, context, nlg, false);
        // compile 将图结构固定为可执行对象，并让每个节点状态交给 RedisSaver 保存。
        graph =
                builder.compile(
                        CompileConfig.builder()
                                .checkpointSaver(saver)
                                .releaseThread(false)
                                .build());
        StateGraph<AgentState> debugBuilder = createGraph(nlu, dst, dpl, context, nlg, true);
        debugGraph =
                debugBuilder.compile(
                        CompileConfig.builder()
                                // RedisSaver 保存每一步的 State；中断点让调用在节点边界返回。
                                .checkpointSaver(saver)
                                .releaseThread(false)
                                .interruptBefore("nlu")
                                .interruptAfter("nlu", "dst", "dpl", "context")
                                .build());
    }

    /** 普通图与调试图共享节点和连线，仅调试图在节点边界中断。 */
    private StateGraph<AgentState> createGraph(
            NluNode nlu, DstNode dst, DplNode dpl, ContextNode context, NlgNode nlg, boolean debug)
            throws Exception {
        // StateGraph 贯穿整次调用共享 AgentState；节点返回字段增量，由框架合并。
        StateGraph<AgentState> builder = new StateGraph<AgentState>(new StateFactory());
        // 注册五个实际处理节点；调试图在外层包装节点以记录明细。
        builder.addNode("nlu", node_async(debugNode("nlu", nlu, debug)));
        builder.addNode("dst", node_async(debugNode("dst", dst, debug)));
        builder.addNode("dpl", node_async(debugNode("dpl", dpl, debug)));
        builder.addNode("context", node_async(debugNode("context", context, debug)));
        builder.addNode("nlg", node_async(debugNode("nlg", nlg, debug)));
        // START 和 END 是虚拟边界节点；普通边表示固定的执行顺序。
        builder.addEdge(START, "nlu");
        builder.addEdge("nlu", "dst");
        builder.addEdge("dst", "dpl");
        // DPL 写入 route 后，条件边决定走知识/记忆上下文分支还是直接回复。
        builder.addConditionalEdges(
                "dpl",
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
            String message, Map<String, String> memoryEntities, String displayUserId) {
        return executeChat(agentId, internalUserId, sessionId, message, memoryEntities, displayUserId);
    }

    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId) {
        validate(userKey, sessionId);
        Map<String, Object> input = prepareInput(agentId, userKey, message, memoryEntities, displayUserId);
        String threadId = threadId(agentId, userKey, sessionId);
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            // 跨实例串行执行同一会话，避免并发覆盖检查点或绕过实体绑定校验。
            RLock sessionLock = redis.getLock("aic4j:chat-lock:" + threadId);
            try {
                if (!sessionLock.tryLock(30, TimeUnit.SECONDS)) throw new MemoryConflictException("该会话正在处理其他请求，请稍后重试");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("等待会话处理时被中断", error);
            }
            try {
            verifySessionEntities(threadId, input);
            AgentState state =
                    graph.invoke(input, config(threadId))
                            .orElseThrow(
                                    new java.util.function.Supplier<IllegalStateException>() {
                                        public IllegalStateException get() {
                                            return new IllegalStateException("图未返回结果");
                                        }
                                    });
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("threadId", threadId);
            result.put("response", state.data().get("response"));
            result.put("nlu", state.data().get("nlu"));
            result.put("dst", state.data().get("dst"));
            result.put("dpl", state.data().get("dpl"));
            result.put("evidence", state.data().get("evidence"));
            result.put("memories", state.data().get("memories"));
            result.put("retrievalNotice", state.data().get("retrievalNotice"));
            result.put("retrieval", state.data().get("retrieval"));
            result.put("nlg", state.data().get("nlg"));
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
            } finally { sessionLock.unlock(); }
        }
    }

    /** 已开始的会话不能切换记忆实体，避免短期历史与另一实体的长期记忆混用。 */
    private void verifySessionEntities(String threadId, Map<String, Object> input) {
        RBucket<String> threadName = redis.getBucket(keys.threadNameKey(threadId), StringCodec.INSTANCE);
        if (!threadName.isExists()) return;
        Optional<StateSnapshot<AgentState>> previous = graph.stateOf(config(threadId));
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

    /** 共享正常对话的参数校验和智能体配置，不重复实现业务逻辑。 */
    private Map<String, Object> prepareInput(
            long agentId, String userKey, String message, Map<String, String> memoryEntities) {
        return prepareInput(agentId, userKey, message, memoryEntities, userKey);
    }

    private Map<String, Object> prepareInput(long agentId, String userKey, String message,
            Map<String, String> memoryEntities, String displayUserId) {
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
                normalizedEntities.put(entry.getKey(), entry.getValue());
            }
        }
        if (message == null || message.isBlank() || message.length() > 8000)
            throw new IllegalArgumentException("消息长度应为 1 至 8000 字符");
        Agent agent = agents.selectById(agentId);
        if (agent == null) throw new IllegalArgumentException("智能体不存在");
        Prompt prompt = agent.promptId == null ? null : prompts.selectById(agent.promptId);
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        AgentOptions setting = options.selectById(agentId);
        input.put(
                "historyTurns",
                setting == null || setting.historyTurns == null ? 6 : setting.historyTurns);
        input.put("message", message);
        input.put("userKey", userKey);
        input.put("agentId", agentId);
        List<Map<String, Object>> mounted = memory.mounts(agentId);
        input.put("hasMemoryMounts", !mounted.isEmpty());
        input.put("memoryEntities", normalizedEntities);
        input.put("entityBindings", entityBindings(agent, userKey, normalizedEntities, mounted));
        input.put("provider", agent.provider);
        input.put("model", agent.model);
        input.put("knowledgeId", agent.knowledgeId == null ? 0 : agent.knowledgeId);
        input.put("memoryLibraryId", agent.memoryLibraryId == null ? 0 : agent.memoryLibraryId);
        String systemPrompt = prompt == null ? "你是一个严谨的 AI 助手。" : prompt.content;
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
            if (field.isEmpty() || "external_user_id".equals(field)) entity = entities.getOrDefault("external_user_id", userKey);
            else if ("userId".equals(field)) entity = entities.getOrDefault("userId", userKey);
            else entity = entities.get(field);
            result.put(String.valueOf(mount.get("libraryId")), entity == null ? "" : entity);
        }
        if (mounted.isEmpty() && agent.memoryLibraryId != null)
            result.put(String.valueOf(agent.memoryLibraryId), entities.getOrDefault("external_user_id", userKey));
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
        return "debug-" + runId;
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
        String threadId = threadId(agentId, userKey, sessionId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            for (StateSnapshot<AgentState> snapshot : graph.getStateHistory(config(threadId))) {
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("node", snapshot.node());
                item.put("next", snapshot.next());
                item.put("checkpointId", snapshot.config().checkPointId().orElse(""));
                item.put("state", snapshot.state().data());
                result.add(item);
            }
        }
        return result;
    }

    public void clearHistory(long agentId, String userKey, String sessionId) {
        validate(userKey, sessionId);
        String threadId = threadId(agentId, userKey, sessionId);
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            // RedisSaver 将外部 threadId 映射到内部线程 ID，再用内部 ID 保存各检查点。
            RBucket<String> threadName =
                    redis.getBucket(keys.threadNameKey(threadId), StringCodec.INSTANCE);
            String storedId = threadName.get();
            if (storedId != null) {
                saver.cleanupThread(storedId);
                threadName.delete();
            }
        }
    }

    private RunnableConfig config(String threadId) {
        return RunnableConfig.builder().threadId(threadId).build();
    }

    private void validate(String userKey, String sessionId) {
        if (userKey == null
                || userKey.isBlank()
                || userKey.length() > 120
                || sessionId == null
                || sessionId.isBlank()
                || sessionId.length() > 120)
            throw new IllegalArgumentException("用户标识和会话标识不能为空且不能超过 120 字符");
    }

    private String threadId(long agentId, String userKey, String sessionId) {
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(
                                    (agentId + "\n" + userKey + "\n" + sessionId)
                                            .getBytes(StandardCharsets.UTF_8));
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
