package com.aic4j.service.impl.conversation;

import com.aic4j.service.impl.memory.MemoryEntityId;
import com.aic4j.service.impl.tool.ToolDirectory;

import static org.bsc.langgraph4j.StateGraph.END;
import com.aic4j.graph.ConversationGraph;
import com.aic4j.model.ModelCallContext;
import java.time.Instant;
import java.util.Objects;
import com.aic4j.entity.Agent;
import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.AgentContextOptions;
import com.aic4j.entity.Prompt;
import com.aic4j.entity.ModelConfig;
import com.aic4j.security.TenantContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.AgentContextOptionsMapper;
import com.aic4j.mapper.PromptMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.entity.ModelRoute;
import com.aic4j.service.GraphService;
import com.aic4j.service.GraphTurn;
import com.aic4j.mapper.GraphPolicyMapper;
import com.aic4j.entity.GraphPolicy;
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
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.StateSnapshot;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

/**
 * LangGraph4j 图服务：构建对话图，执行普通、第三方和断点调试会话。
 * 图按 NLU、DST、DPL、技能、上下文和 NLG 节点运行；RedisSaver 按线程保存检查点。
 * 会话实体绑定和并发锁用于防止短期历史与其他实体的长期记忆混用。
 */
@Service
public class GraphServiceImpl implements GraphService {
    private com.aic4j.service.RagGrantService ragGrants;

    /** 注入第三方版本授权服务，在会话恢复之前隔离权限已变化的历史。 */
    @org.springframework.beans.factory.annotation.Autowired
    public void setRagGrants(com.aic4j.service.RagGrantService ragGrants) {
        this.ragGrants = ragGrants;
    }

    private final AgentMapper agents;
    private final GraphPolicyMapper policies;
    private final TurnReceipts receipts;
    private final AgentOptionsMapper options;
    private final AgentContextOptionsMapper contextOptions;
    private final PromptMapper prompts;
    private final ModelConfigMapper modelConfigs;
    private final ToolDirectory toolDirectory;
    private final CompiledGraph<AgentState> graph;
    private final CompiledGraph<AgentState> compatibleGraph;
    private final CompiledGraph<AgentState> debugGraph;
    private final RedisSaver saver;
    private final RedissonClient redis;
    private final KeyNamingStrategy keys;
    private final KeyNamingStrategy compatibleKeys;
    private final MemoryManagementService memory;
    private final PermissionService permissions;
    private final Object[] locks = new Object[64];

    /**
     * 注入图节点、数据访问接口和 Redis 服务，并编译普通图、兼容接口图及断点调试图。
     * 兼容接口图使用独立的检查点命名空间和 61 分钟 TTL；调试图在节点边界设置中断点。
     *
     * @param agents 智能体配置数据访问接口
     * @param options 智能体运行选项数据访问接口
     * @param contextOptions 智能体上下文选项数据访问接口
     * @param prompts 提示词模板数据访问接口
     * @param modelConfigs 模型配置数据访问接口
     * @param toolDirectory 校验接入凭据和外部工具授权
     * @param saver 普通图和调试图使用的 Redis 检查点保存器
     * @param redis 用于兼容检查点及会话锁的 Redisson 客户端
     * @param keys 普通检查点使用的键命名策略
     * @param conversation 区分单步与普通会话的图定义
     * @param memory 长期记忆读取和抽取任务服务
     * @param permissions 当前管理端成员权限服务
     * @throws Exception 图结构构建或编译失败时抛出
     */
    public GraphServiceImpl(
            AgentMapper agents, GraphPolicyMapper policies, TurnReceipts receipts,
            AgentOptionsMapper options,
            AgentContextOptionsMapper contextOptions,
            PromptMapper prompts,
            ModelConfigMapper modelConfigs, ToolDirectory toolDirectory,
            RedisSaver saver,
            RedissonClient redis,
            KeyNamingStrategy keys,
            ConversationGraph conversation,
            MemoryManagementService memory,
            PermissionService permissions)
            throws Exception {
        this.agents = agents;
        this.policies = policies;
        this.receipts = receipts;
        this.options = options;
        this.contextOptions = contextOptions;
        this.prompts = prompts;
        this.modelConfigs = modelConfigs;
        this.toolDirectory = toolDirectory;
        this.saver = saver;
        this.redis = redis;
        this.keys = keys;
        this.compatibleKeys = new CompatibleKeys(keys);
        this.memory = memory;
        this.permissions = permissions;
        for (int index = 0; index < locks.length; index++) locks[index] = new Object();
        graph = conversation.compile(saver, false);
        RedisSaver compatibleSaver = RedisSaver.builder().redissonClient(redis)
                .keyNamingStrategy(compatibleKeys).ttl(61, TimeUnit.MINUTES).build();
        compatibleGraph = conversation.compile(compatibleSaver, false);
        debugGraph = conversation.compile(saver, true);
    }

    /**
     * 使用普通会话入口执行一轮图对话，缺省未传入的自定义实体字段。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chat(
            long agentId, String userKey, String sessionId, String message) {
        return chat(agentId, userKey, sessionId, message, Map.of());
    }

    /**
     * 使用普通会话入口执行一轮图对话，缺省未传入的自定义实体字段。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chat(
            long agentId,
            String userKey,
            String sessionId,
            String message,
            Map<String, String> memoryEntities) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, userKey);
    }

    /**
     * 使用第三方凭据和内部用户标识执行图对话，传递可选技能、输入及工具确认信息。
     *
     * @param agentId 当前租户内的智能体标识
     * @param internalUserId 第三方入口使用的内部用户或实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param displayUserId 可供提示词展示的用户标识
     * @param accessKeyId 第三方接入凭据标识
     * @param skillCode 本轮显式指定的技能编码，可为空
     * @param skillVersion 可选技能版本；指定时必须同时指定技能编码
     * @param skillInput 传给技能的结构化输入
     * @param confirmTools 是否确认本轮执行外部工具
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chatExternal(long agentId, String internalUserId, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools) {
        return executeChat(agentId, internalUserId, sessionId, message, memoryEntities, displayUserId,
                Map.of(), Map.of(), null, false, accessKeyId, skillCode, skillVersion, skillInput, confirmTools);
    }

    /**
     * 使用第三方凭据和内部用户标识执行图对话，传递可选技能、输入及工具确认信息。
     *
     * @param agentId 当前租户内的智能体标识
     * @param internalUserId 第三方入口使用的内部用户或实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param displayUserId 可供提示词展示的用户标识
     * @param accessKeyId 第三方接入凭据标识
     * @param skillCode 本轮显式指定的技能编码，可为空
     * @param skillVersion 可选技能版本；指定时必须同时指定技能编码
     * @param skillInput 传给技能的结构化输入
     * @param confirmTools 是否确认本轮执行外部工具
     * @param confirmedToolIds 用户确认的工具标识列表；null 使用旧式整体确认
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chatExternal(long agentId, String internalUserId, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools,
            List<String> confirmedToolIds) {
        return executeChat(agentId, internalUserId, sessionId, message, memoryEntities, displayUserId,
                Map.of(), Map.of(), null, false, accessKeyId, skillCode, skillVersion, skillInput, confirmTools, confirmedToolIds);
    }

    /**
     * 以普通会话入口执行图对话，可显式指定本轮技能及工具确认信息。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param skillCode 本轮显式指定的技能编码，可为空
     * @param skillInput 传给技能的结构化输入
     * @param confirmTools 是否确认本轮执行外部工具
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chatWithSkill(long agentId, String userKey, String sessionId, String message,
            Map<String, String> memoryEntities, String skillCode, Map<String, Object> skillInput, boolean confirmTools) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, userKey,
                Map.of(), Map.of(), null, false, 0, skillCode, null, skillInput, confirmTools);
    }

    /**
     * 以普通会话入口执行图对话，可显式指定本轮技能及工具确认信息。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param skillCode 本轮显式指定的技能编码，可为空
     * @param skillInput 传给技能的结构化输入
     * @param confirmTools 是否确认本轮执行外部工具
     * @param confirmedToolIds 用户确认的工具标识列表；null 使用旧式整体确认
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chatWithSkill(long agentId, String userKey, String sessionId, String message,
            Map<String, String> memoryEntities, String skillCode, Map<String, Object> skillInput, boolean confirmTools,
            List<String> confirmedToolIds) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, userKey,
                Map.of(), Map.of(), null, false, 0, skillCode, null, skillInput, confirmTools, confirmedToolIds);
    }

    /**
     * 使用百炼兼容入口执行图对话，传递按库实体、提示词变量和可选模型；检查点使用独立命名空间。
     *
     * @param agentId 当前租户内的智能体标识
     * @param sessionUserId 兼容入口使用的内部会话用户标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param libraryEntities 兼容入口按记忆库指定的实体标识映射
     * @param promptVariables 兼容入口提供的提示词变量映射
     * @param modelId 可选的模型名称覆盖值
     * @param displayUserId 可供提示词展示的用户标识
     * @param accessKeyId 第三方接入凭据标识
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chatCompatible(long agentId, String sessionUserId, String sessionId,
            String message, Map<String, String> libraryEntities, Map<String, String> promptVariables,
            String modelId, String displayUserId, long accessKeyId) {
        return executeChat(agentId, sessionUserId, sessionId, message, Map.of(), displayUserId,
                libraryEntities, promptVariables, modelId, true, accessKeyId, null, null, null, false);
    }

    /**
     * 使用百炼兼容入口执行图对话，传递按库实体、提示词变量和可选模型；检查点使用独立命名空间。
     *
     * @param agentId 当前租户内的智能体标识
     * @param sessionUserId 兼容入口使用的内部会话用户标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param libraryEntities 兼容入口按记忆库指定的实体标识映射
     * @param promptVariables 兼容入口提供的提示词变量映射
     * @param modelId 可选的模型名称覆盖值
     * @param displayUserId 可供提示词展示的用户标识
     * @param accessKeyId 第三方接入凭据标识
     * @param confirmTools 是否确认本轮执行外部工具
     * @param confirmedToolIds 用户确认的工具标识列表；null 使用旧式整体确认
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    public Map<String, Object> chatCompatible(long agentId, String sessionUserId, String sessionId,
            String message, Map<String, String> libraryEntities, Map<String, String> promptVariables,
            String modelId, String displayUserId, long accessKeyId, boolean confirmTools, List<String> confirmedToolIds) {
        return executeChat(agentId, sessionUserId, sessionId, message, Map.of(), displayUserId,
                libraryEntities, promptVariables, modelId, true, accessKeyId, null, null, null, confirmTools, confirmedToolIds);
    }

    /**
     * 为完整图对话入口补充此重载未提供的默认参数，再委托统一执行流程。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param displayUserId 可供提示词展示的用户标识
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, displayUserId,
                Map.of(), Map.of(), null, false);
    }

    /**
     * 为完整图对话入口补充此重载未提供的默认参数，再委托统一执行流程。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param displayUserId 可供提示词展示的用户标识
     * @param libraryEntities 兼容入口按记忆库指定的实体标识映射
     * @param promptVariables 兼容入口提供的提示词变量映射
     * @param modelId 可选的模型名称覆盖值
     * @param compatible 是否使用兼容入口的图及检查点命名空间
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            Map<String, String> libraryEntities, Map<String, String> promptVariables, String modelId,
            boolean compatible) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, displayUserId,
                libraryEntities, promptVariables, modelId, compatible, compatible ? -1 : 0, null, null, null, false);
    }

    /**
     * 为完整图对话入口补充此重载未提供的默认参数，再委托统一执行流程。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param sessionId 调用方提供的会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param displayUserId 可供提示词展示的用户标识
     * @param libraryEntities 兼容入口按记忆库指定的实体标识映射
     * @param promptVariables 兼容入口提供的提示词变量映射
     * @param modelId 可选的模型名称覆盖值
     * @param compatible 是否使用兼容入口的图及检查点命名空间
     * @param accessKeyId 第三方接入凭据标识
     * @param skillCode 本轮显式指定的技能编码，可为空
     * @param skillVersion 可选技能版本；指定时必须同时指定技能编码
     * @param skillInput 传给技能的结构化输入
     * @param confirmTools 是否确认本轮执行外部工具
     * @return 回答、各节点结果、检索证据及长期记忆写入任务状态
     */
    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            Map<String, String> libraryEntities, Map<String, String> promptVariables, String modelId,
            boolean compatible, long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools) {
        return executeChat(agentId, userKey, sessionId, message, memoryEntities, displayUserId, libraryEntities,
                promptVariables, modelId, compatible, accessKeyId, skillCode, skillVersion, skillInput, confirmTools, null);
    }

    /**
     * 执行一轮完整图对话，并在模型回答后按权限为长期记忆创建抽取任务。
     * 调用前校验会话、技能版本及确认工具范围；同一线程先获取本地锁和 Redis 锁，
     * 再检查已保存的实体绑定，避免并发覆盖检查点或把一个会话切换到其他实体。
     *
     * @param agentId 智能体标识
     * @param userKey 图检查点与默认记忆读取使用的内部用户标识
     * @param sessionId 调用方会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 各挂载所需的记忆实体字段
     * @param displayUserId 可用于提示词展示的用户标识
     * @param libraryEntities 兼容接口按库指定的实体标识
     * @param promptVariables 兼容接口提供的提示词变量
     * @param modelId 可选的模型标识覆盖值
     * @param compatible 是否使用独立命名空间和过期策略的兼容接口图
     * @param accessKeyId 第三方接入凭据标识；非第三方入口使用约定的内部值
     * @param skillCode 本轮显式指定的技能编码，可为空
     * @param skillVersion 技能版本，可为空；非空时必须指定技能编码
     * @param skillInput 传给技能的结构化输入
     * @param confirmTools 用户是否确认执行外部工具
     * @param confirmedToolIds 用户明确确认的工具范围；null 表示旧式整体确认
     * @return 回答、节点结果、知识与记忆证据、检索状态以及记忆写入任务状态
     * @throws IllegalArgumentException 会话、技能版本或工具确认参数无效时抛出
     */
    private Map<String, Object> executeChat(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            Map<String, String> libraryEntities, Map<String, String> promptVariables, String modelId,
            boolean compatible, long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput,
            boolean confirmTools, List<String> confirmedToolIds) {
        // 旧接口只用于传递意图。布尔值或工具列表均不能代替对具体参数的授权。
        return run(new GraphTurn(agentId, userKey, sessionId, message, memoryEntities, displayUserId, libraryEntities,
                promptVariables, modelId, compatible, accessKeyId, skillCode, skillVersion, skillInput, null, null, false));
    }

    /**
     * 发起或恢复一轮对话。会话归属、记忆实体、资料授权均由服务端重建。
     * 等待用户批准时已经生成断点，返回后释放锁，新的提问不能覆盖待办。
     *
     * @param turn 已鉴权的控制台、开放或兼容调用
     * @return 最终回复、现有待办或下一项需要确认的动作
     */
    @Override
    public Map<String, Object> run(GraphTurn turn) {
        validate(turn.userKey(), turn.sessionId());
        if (turn.version() != null && !turn.version().isBlank() && (turn.skillCode() == null || turn.skillCode().isBlank()))
            throw new IllegalArgumentException("指定技能版本时必须同时指定技能编码");
        String message = turn.decision() == null ? turn.message() : "查看当前动作";
        Map<String, Object> input = prepareInput(turn.agentId(), turn.userKey(), message, turn.memoryEntities(),
                turn.displayUserId(), turn.libraries(), turn.variables(), turn.modelId());
        long knowledgeId = ((Number) input.get("knowledgeId")).longValue();
        String scope = turn.keyId() > 0 && knowledgeId > 0 ? ragGrants.scope(turn.keyId(), knowledgeId) : "";
        // 第三方凭据轮换、标签过滤变化时隔离旧资料。管理端按实际操作人隔离同名调试用户。
        String thread = threadId(turn.agentId(), turn.userKey(), turn.sessionId());
        if (turn.keyId() > 0) {
            thread += ":key:" + turn.keyId();
            // 与长期记忆共享范围分离，授权变化后拒绝从旧回执或短期历史读取工具结果。
            input.put("toolScope", toolDirectory.accessStamp(turn.agentId(), turn.keyId()));
        }
        if (!scope.isEmpty()) thread += ":rag:" + scope;
        List<List<String>> tags = ModelCallContext.knowledgeTagGroups(knowledgeId);
        if (tags != null && !tags.isEmpty()) thread += ":tags:" + receipts.digest(tags);
        CompiledGraph<AgentState> selected = turn.compatible() ? compatibleGraph : graph;
        KeyNamingStrategy naming = turn.compatible() ? compatibleKeys : keys;
        RLock lock = lockSession(thread);
        try (ModelCallContext local = ModelCallContext.active() ? null : ModelCallContext.open(null, null, null, false)) {
            ModelCallContext.bindAgent(turn.agentId());
            ModelCallContext.bindModelVersion((String) input.get("modelVersion"));
            Optional<StateSnapshot<AgentState>> previous = ownedSession(thread, turn.userKey(), selected, naming);
            verifySessionEntities(previous, input);
            StateSnapshot<AgentState> waiting = previous.isPresent() && "execute".equals(previous.get().next())
                    && Boolean.TRUE.equals(previous.get().state().data().get("toolPending")) ? previous.get() : null;
            if (turn.decision() != null) return resume(turn, input, thread, selected, waiting);
            if (turn.keyId() > 0 && previous.isPresent()) {
                Map<String, Object> prior = previous.get().state().data();
                if (!Objects.equals(input.get("toolScope"), prior.get("toolScope"))
                        && (prior.containsKey("toolScope") || Boolean.TRUE.equals(prior.get("toolPending"))
                        || !String.valueOf(prior.getOrDefault("toolResults", "")).isBlank()))
                    throw new SecurityException("接入工具授权已变化，请新建会话");
            }
            if (previous.isPresent()) verifyPermissionScope(previous.get().state().data());
            if (waiting != null) {
                if (Objects.equals(turn.requestId(), waiting.state().data().get("requestId"))
                        && receipts.matches(waiting.state().data(), turn))
                    return pending(waiting, receipts.configScope(input).equals(waiting.state().data().get("configScope")));
                throw new MemoryConflictException("本会话有待确认操作，请先确认或取消");
            }
            String requestId = turn.requestId() == null ? UUID.randomUUID().toString() : turn.requestId();
            if (!requestId.matches("[a-zA-Z0-9_.:-]{1,128}")) throw new IllegalArgumentException("请求编号格式无效");
            // 清空历史后即使复用同一会话名和请求号，也不得关联到先前的工具账本或记忆抽取任务。
            String sessionEpoch = previous.isPresent()
                    ? previous.get().state().<String>value("sessionEpoch").orElse("legacy")
                    : UUID.randomUUID().toString();
            input.put("sessionEpoch", sessionEpoch);
            String turnId = receipts.digest(List.of(thread, sessionEpoch, requestId, turn.compatible()));
            if (turn.requestId() != null) {
                // 请求重放时先校验原消息和配置，不能把同一个请求编号用于另一个问题。
                Map<String, Object> cached = receipts.load(turnId, turn, input);
                if (cached != null) return cached;
                if (previous.isPresent() && turnId.equals(previous.get().state().data().get("turnId"))) {
                    Map<String, Object> saved = previous.get().state().data();
                    if (!receipts.configScope(input).equals(saved.get("configScope")) || !receipts.matches(saved, turn)) throw new MemoryConflictException("请求编号已被其他内容使用");
                    if (turnId.equals(saved.get("committedTurnId"))) return finish(turn, saved);
                    throw new MemoryConflictException("该请求尚未完成，请核对当前会话状态");
                }
            }
            initialize(input, thread, turnId, requestId);
            input.put("requestHash", receipts.fingerprint(turn));
            input.put("cacheResult", turn.requestId() != null);
            input.put("skillAccessKeyId", turn.keyId());
            input.put("requestedSkillCode", turn.skillCode() == null ? "" : turn.skillCode());
            input.put("requestedSkillVersion", turn.version() == null ? "" : turn.version());
            input.put("skillInput", turn.input() == null ? Map.of() : turn.input());
            input.put("evaluationMode", turn.evaluation());
            selected.invoke(input, config(thread)).orElseThrow();
            // 图运行期间若行列授权发生变化，不再向调用方写出旧范围的证据。
            if (!scope.isEmpty() && !scope.equals(ragGrants.scope(turn.keyId(), knowledgeId)))
                throw new SecurityException("知识授权范围已更新，请重新发起请求");
            return afterInvoke(turn, selected, thread);
        } finally {
            try { if (turn.compatible()) expireCompatibleIndexes(thread); }
            finally { lock.unlock(); }
        }
    }

    /**
     * 每轮覆盖临时状态。普通图会从 Redis 自动合并上一轮字段，只有历史、摘录及槽位允许跨轮沿用。
     * @param input 本轮的智能体与身份配置
     * @param thread 经过租户和授权范围隔离的会话
     * @param turnId 用于关联用户原话、技能、工具和记忆任务的稳定编号
     * @param requestId 调用方提供或平台分配的请求标识
     */
    private void initialize(Map<String, Object> input, String thread, String turnId, String requestId) {
        input.put("graphVersion", "v2");
        input.put("threadId", thread);
        input.put("requestId", requestId);
        input.put("turnId", turnId);
        input.put("configScope", receipts.configScope(input));
        for (String key : List.of("tool", "toolConfirmation", "prepared", "verify", "nlg", "build", "skill",
                "observation", "commit", "proposal", "retrieval", "dpl", "nlu", "dst")) input.put(key, Map.of());
        for (String key : List.of("trace", "debugTrace", "confirmedToolIds", "evidence", "memories")) input.put(key, List.of());
        for (String key : List.of("response", "toolResults", "toolSession", "checkedText", "approval", "draft",
                "clarification", "observeRoute", "retryBranch", "plannerRequestId")) input.put(key, "");
        for (String key : List.of("toolPending", "skillToolsConfirmed", "confirmToolScopeProvided", "fastPath",
                "reviewRequired", "evaluationMode", "debugMode")) input.put(key, false);
        input.put("skillRunId", 0L);
    }

    /** 对暂停和完成分别处理。等待确认时禁止写入历史回复或派发记忆任务。 */
    private Map<String, Object> afterInvoke(GraphTurn turn, CompiledGraph<AgentState> selected, String thread) {
        StateSnapshot<AgentState> snapshot = selected.getState(config(thread));
        if ("execute".equals(snapshot.next()) && Boolean.TRUE.equals(snapshot.state().data().get("toolPending")))
            return pending(snapshot, true);
        if (!END.equals(snapshot.next())) throw new IllegalStateException("图未到达可提交的终点");
        return finish(turn, snapshot.state().data());
    }

    /**
     * 只向原请求主体返回当前动作的确认信息，不允许把执行游标交给客户端。
     * <p>
     * 已撤销的授权仍允许原主体取消操作。此时只保留服务端比对所需的凭据，
     * 不回显以前获准查看的工具、目标、参数、知识证据或记忆。
     *
     * @param snapshot 通过线程和主体校验的最新待办检查点
     * @param allowed 当前权限及配置与发起时是否一致，批准时仍需重新查验
     * @return 前端显示的待办；approvalAllowed 为 false 时只能取消
     */
    private Map<String, Object> pending(StateSnapshot<AgentState> snapshot, boolean allowed) {
        Map<String, Object> confirmation = new LinkedHashMap<>();
        if (snapshot.state().data().get("toolConfirmation") instanceof Map<?, ?> source) {
            for (Map.Entry<?, ?> item : source.entrySet()) {
                String key = item.getKey().toString();
                if (allowed || "token".equals(key) || "expiresAt".equals(key))
                    confirmation.put(key, item.getValue());
            }
        }
        confirmation.put("approvalAllowed", allowed);
        confirmation.put("checkpointId", snapshot.config().checkPointId().orElseThrow());
        return Map.of("status", "NEEDS_CONFIRMATION", "confirmation", confirmation,
                "requestId", snapshot.state().data().get("requestId"), "response", allowed
                        ? "请核对目标和参数后确认本次操作。" : "配置或授权发生变化，请取消原操作并新建会话。");
    }

    /**
     * 恢复从当前动作开始。批准或取消只能作用于完全相同的检查点，原问题和工具参数从服务端取出。
     * @param waiting 持有会话锁后取得的当前检查点，可能没有待办
     * @return 最新流程结果；查看待办时不会推进图
     */
    private Map<String, Object> resume(GraphTurn turn, Map<String, Object> input, String thread,
            CompiledGraph<AgentState> selected, StateSnapshot<AgentState> waiting) {
        GraphTurn.Decision decision = turn.decision();
        if (waiting == null) {
            if (decision.approved() == null) return Map.of("status", "NONE");
            throw new MemoryConflictException("该操作已处理、已失效或不属于当前会话");
        }
        Map<String, Object> fields = waiting.state().data();
        if (!"v2".equals(fields.get("graphVersion")) || !thread.equals(fields.get("threadId"))
                || ((Number) fields.get("skillAccessKeyId")).longValue() != turn.keyId())
            throw new SecurityException("待确认操作与当前调用主体不一致");
        Map<?, ?> action = (Map<?, ?>) fields.get("toolConfirmation");
        boolean expired = !Instant.parse(String.valueOf(action.get("expiresAt"))).isAfter(Instant.now());
        boolean sameScope = receipts.configScope(input).equals(fields.get("configScope"));
        if (decision.approved() == null && !expired) return pending(waiting, sameScope);
        if (decision.approved() != null && (!waiting.config().checkPointId().orElseThrow().equals(decision.checkpointId())
                || decision.token() == null || decision.token().length() > 128 || !decision.token().equals(action.get("token"))))
            throw new MemoryConflictException("确认凭据或检查点已失效，请刷新待办");
        if (!expired && Boolean.TRUE.equals(decision.approved())) {
            if (!sameScope)
                throw new MemoryConflictException("智能体配置或资源权限已变化，请取消旧操作后重试");
            ConsoleIdentity actor = ConsoleContext.optional();
            if (actor != null && ((Number) fields.get("skillRunId")).longValue() > 0
                    && !permissions.effective(actor).containsAll(List.of("tenant.skills.run", "tenant.skills.read")))
                throw new SecurityException("技能权限已撤销");
        }
        String approval = expired ? "EXPIRED" : Boolean.TRUE.equals(decision.approved()) ? "APPROVED" : "CANCELLED";
        selected.invoke(GraphInput.resume(Map.of("approval", approval)), config(thread)).orElseThrow();
        Map<String, Object> result = afterInvoke(turn, selected, thread);
        if (sameScope) return result;
        // 授权失效后只能取消或过期。只回执最终状态，严禁把旧轨迹、证据与记忆带给现在的主体。
        return Map.of("status", "COMPLETED", "requestId", fields.get("requestId"),
                "response", "EXPIRED".equals(approval) ? "待确认操作已过期。" : "已取消本次操作。");
    }

    /** 单轮成功后才创建任务。入队失败时保留回答，相同请求可以补交，不重复推理。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> finish(GraphTurn turn, Map<String, Object> data) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "COMPLETED");
        for (String key : List.of("threadId", "turnId", "requestId", "graphVersion", "modelEngine", "modelToolsEnabled", "response", "nlu", "dst", "dpl",
                "skill", "evidence", "memories", "retrievalNotice", "retrieval", "observation", "tool", "build",
                "nlg", "verify", "commit", "trace")) {
            if (data.containsKey(key)) result.put(key, data.get(key));
        }
        ConsoleIdentity actor = ConsoleContext.optional();
        String turnId = data.get("turnId").toString();
        if (actor != null && !permissions.effective(actor).contains("tenant.memory.write"))
            result.put("memoryWrite", Map.of("status", "NO_PERMISSION", "tasks", List.of(), "message", "当前账号没有长期记忆写入权限"));
        else if (Boolean.TRUE.equals(data.get("fastPath")) || Boolean.TRUE.equals(data.get("evaluationMode"))
                || !String.valueOf(data.getOrDefault("clarification", "")).isBlank())
            result.put("memoryWrite", Map.of("status", "NOT_QUEUED", "tasks", List.of()));
        else try {
            List<Map<String, Object>> tasks = memory.enqueueTurn(turn.agentId(), turn.userKey(), turn.sessionId(),
                    data.get("message").toString(), (Map<String, String>) data.get("memoryEntities"),
                    previousUserMessages(data.get("history")), turnId);
            result.put("memoryWrite", Map.of("status", tasks.isEmpty() ? "NOT_QUEUED" : "QUEUED", "tasks", tasks));
        } catch (RuntimeException error) {
            result.put("memoryTaskError", "记忆抽取任务创建失败，请检查服务日志");
            result.put("memoryWrite", Map.of("status", "FAILED", "tasks", List.of(), "message", "记忆抽取任务创建失败"));
        }
        if (Boolean.TRUE.equals(data.get("cacheResult")) && !result.containsKey("memoryTaskError"))
            receipts.save(turnId, data, result, turn.compatible());
        return result;
    }

    /** 同一会话只能沿用原有记忆实体绑定，不允许借恢复切换到另一名用户。 */
    /**
     * 管理员调整角色后，不能沿用旧权限时期的历史资料。待办的取消和清理仍允许原主体操作。
     *
     * @param saved 已核对租户、会话和操作人的检查点状态
     */
    private void verifyPermissionScope(Map<String, Object> saved) {
        ConsoleIdentity actor = ConsoleContext.optional();
        if (actor != null && saved.get("permissionScope") instanceof String before
                && !before.equals(receipts.digest(new java.util.TreeSet<>(permissions.effective(actor)))))
            throw new SecurityException("会话权限已变化，请新建会话");
    }

    private void verifySessionEntities(Optional<StateSnapshot<AgentState>> previous, Map<String, Object> input) {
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

    /**
     * 使用普通图和键策略读取会话，并核对检查点所属用户。
     *
     * @param threadId 图线程标识
     * @param userKey 当前内部用户或实体标识
     * @return 不存在会话时为空；校验成功时返回会话状态快照
     */
    private Optional<StateSnapshot<AgentState>> ownedSession(String threadId, String userKey) {
        return ownedSession(threadId, userKey, graph, keys);
    }

    /**
     * 读取指定图的已有会话，并检查状态快照中的 userKey 是否属于当前实体。
     * Redis 中不存在该线程名称时视为新会话；有线程但无法读取快照时拒绝继续。
     *
     * @param threadId 图线程标识
     * @param userKey 当前内部用户或实体标识
     * @param activeGraph 本次入口使用的已编译图
     * @param activeKeys 当前图的检查点键命名策略
     * @return 不存在会话时为空；归属校验成功时返回状态快照
     * @throws MemoryConflictException 会话无法核验或不属于当前实体时抛出
     */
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

    /** 框架为检查点设置 TTL；补充同一线程的索引和元数据过期时间。
     * @param threadId 图运行线程标识。
     */
    private void expireCompatibleIndexes(String threadId) {
        String stored = (String) redis.getBucket(compatibleKeys.threadNameKey(threadId), StringCodec.INSTANCE).get();
        if (stored == null) return;
        redis.getBucket(compatibleKeys.threadKey(stored), StringCodec.INSTANCE).expire(Duration.ofMinutes(61));
        redis.getBucket(compatibleKeys.checkpointsKey(stored), StringCodec.INSTANCE).expire(Duration.ofMinutes(61));
    }

    /**
     * 为百炼兼容接口的检查点键添加独立前缀，再委托原命名策略生成 Redis 键。
     * 这样兼容调用不会与普通对话使用相同的键空间。
     */
    private static final class CompatibleKeys implements KeyNamingStrategy {
        private final KeyNamingStrategy delegate;
        /**
         * 创建兼容接口键命名包装器。
         *
         * @param delegate RedisSaver 原有的键命名策略
         */
        private CompatibleKeys(KeyNamingStrategy delegate) { this.delegate = delegate; }
        /**
         * 给传入的线程或检查点标识添加兼容接口前缀。
         *
         * @param value 原始标识
         * @return 添加 dashscope- 前缀后的标识
         */
        private String name(String value) { return "dashscope-" + value; }
        /**
         * 生成兼容接口的线程数据键。
         *
         * @param id 原始线程标识
         * @return 委托策略生成的线程数据键
         */
        public String threadKey(String id) { return delegate.threadKey(name(id)); }
        /**
         * 生成兼容接口的线程名称映射键。
         *
         * @param id 原始线程标识
         * @return 委托策略生成的线程名称映射键
         */
        public String threadNameKey(String id) { return delegate.threadNameKey(name(id)); }
        /**
         * 生成兼容接口的单个检查点键。
         *
         * @param id 原始检查点标识
         * @return 委托策略生成的检查点键
         */
        public String checkpointKey(String id) { return delegate.checkpointKey(name(id)); }
        /**
         * 生成兼容接口的检查点集合键。
         *
         * @param id 原始线程标识
         * @return 委托策略生成的检查点集合键
         */
        public String checkpointsKey(String id) { return delegate.checkpointsKey(name(id)); }
        /**
         * 返回委托策略前缀与兼容接口前缀的组合。
         *
         * @return 兼容接口 Redis 键前缀
         */
        public String keyPrefix() { return delegate.keyPrefix() + "dashscope-"; }
    }

    /**
     * 为图输入组装入口补充未提供的展示用户或兼容接口参数，再委托统一校验流程。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @return 校验后的智能体、资源、模型和消息等图初始状态字段
     */
    private Map<String, Object> prepareInput(
            long agentId, String userKey, String message, Map<String, String> memoryEntities) {
        return prepareInput(agentId, userKey, message, memoryEntities, userKey);
    }

    /**
     * 为图输入组装入口补充未提供的展示用户或兼容接口参数，再委托统一校验流程。
     *
     * @param agentId 当前租户内的智能体标识
     * @param userKey 普通会话使用的内部用户或记忆实体标识
     * @param message 本轮用户原话
     * @param memoryEntities 挂载记忆库时使用的自定义实体字段映射
     * @param displayUserId 可供提示词展示的用户标识
     * @return 校验后的智能体、资源、模型和消息等图初始状态字段
     */
    private Map<String, Object> prepareInput(long agentId, String userKey, String message,
            Map<String, String> memoryEntities, String displayUserId) {
        return prepareInput(agentId, userKey, message, memoryEntities, displayUserId, Map.of(), Map.of(), null);
    }

    /**
     * 校验本轮用户输入和实体字段，读取智能体、提示词、模型及挂载配置，组装图初始状态。
     * 内置身份字段不能覆盖当前用户；兼容接口允许按库绑定实体，并限制提示词变量数量和长度。
     *
     * @param agentId 当前智能体标识
     * @param userKey 内部用户或实体标识
     * @param message 本轮用户消息，长度为 1～8000 字符
     * @param memoryEntities 自定义记忆实体字段，最多 30 项
     * @param displayUserId 用于替换提示词中 user_key 的展示标识
     * @param libraryEntities 兼容接口按记忆库标识指定的实体值
     * @param promptVariables 调用方提供的提示词变量，最多 10 项
     * @param modelId 可选的模型名称；非空时必须在当前范围内唯一
     * @return 可提交给图执行的初始状态字段
     * @throws IllegalArgumentException 输入、实体字段、模型或提示词变量无效时抛出
     */
    private Map<String, Object> prepareInput(long agentId, String userKey, String message,
            Map<String, String> memoryEntities, String displayUserId, Map<String, String> libraryEntities,
            Map<String, String> promptVariables, String modelId) {
        // 校验实体字段名称和标识，保留原文大小写；禁止调用方直接使用系统保留的按库前缀。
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
        // 根据智能体配置组装短期记忆轮数、绑定资源、模型和初始提示词。
        Prompt prompt = agent.promptId == null ? null : prompts.selectById(agent.promptId);
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        AgentOptions setting = options.selectById(agentId);
        AgentContextOptions contextSetting = contextOptions.selectById(agentId);
        GraphPolicy policy = policies.selectById(agentId);
        input.put("reviewMode", policy == null ? "EVIDENCE" : policy.reviewMode);
        input.put(
                "historyTurns",
                setting == null || setting.historyTurns == null ? 6 : setting.historyTurns);
        input.put("historyArchiveEnabled", contextSetting != null && Boolean.TRUE.equals(contextSetting.archiveEnabled));
        input.put("message", message);
        input.put("userKey", userKey);
        input.put("agentId", agentId);
        // 智能体用途作为规划参考数据，不能代替租户和资源授权。
        input.put("agentName", agent.name == null ? "" : agent.name);
        input.put("agentDescription", agent.description == null ? "" : agent.description);
        List<Map<String, Object>> mounted = memory.mounts(agentId);
        input.put("hasMemoryMounts", !mounted.isEmpty());
        ConsoleIdentity actor = ConsoleContext.optional();
        if (actor != null) {
            input.put("permissionScope", receipts.digest(new java.util.TreeSet<>(permissions.effective(actor))));
            input.put("toolScope", toolDirectory.accessStamp(agentId, 0));
        }
        input.put("memoryEntities", normalizedEntities);
        input.put("entityBindings", entityBindings(agent, userKey, normalizedEntities, mounted));
        input.put("provider", agent.provider);
        input.put("model", agent.model);
        // 兼容调用的 model_id 仅用于核对绑定值。按名称切换租户内其他模型可能改变出站数据的目的地。
        if (modelId != null && !modelId.isBlank() && !modelId.equals(agent.model))
            throw new SecurityException("接入凭据只允许使用智能体绑定的模型");
        ModelConfig config = "DEMO".equals(agent.provider) ? null
                : modelConfigs.findByProviderAndModel(agent.provider, agent.model);
        ModelRoute route = config == null ? null : config.route;
        input.put("modelVersion", receipts.modelVersion(config));
        // 配置摘要绑定模型路由和凭据版本，检查点只保存摘要和公开的引擎名称。
        input.put("modelEngine", "DEMO".equals(agent.provider) ? "DEMO" : route == null ? "DIRECT" : route.engine);
        input.put("modelToolsEnabled", route == null || Boolean.TRUE.equals(route.toolsEnabled));
        input.put("agentConfigHash", receipts.digest(java.util.Arrays.asList(agent, prompt, mounted, promptVariables,
                input.get("modelVersion"))));
        input.put("knowledgeId", agent.knowledgeId == null ? 0 : agent.knowledgeId);
        input.put("memoryLibraryId", agent.memoryLibraryId == null ? 0 : agent.memoryLibraryId);
        String systemPrompt = prompt == null ? "你是一个严谨的 AI 助手。" : prompt.content;
        // 自定义变量不能覆盖系统的 user_key 和 message；替换前限制名称与值长度。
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

    /**
     * 把每个挂载库与本轮解析出的实体标识组成稳定映射，供同一会话后续比较。
     * 兼容旧版默认记忆库；没有提供对应实体值时使用空字符串记录绑定。
     *
     * @param agent 当前智能体，可能包含旧版默认记忆库
     * @param userKey 默认内部用户标识
     * @param entities 已规范化的自定义或按库实体字段
     * @param mounted 当前智能体显式挂载的记忆库视图
     * @return 按库标识排序的“记忆库标识→实体标识”映射
     */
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

    /**
     * 从图历史中跳过当前用户消息，向前查找最多三条非空且不超过 4000 字符的用户原话。
     * 返回时恢复时间顺序，供本轮长期记忆抽取参考；非列表历史返回空列表。
     *
     * @param rawHistory 图状态中的原始消息历史
     * @return 按时间顺序排列的此前用户消息
     */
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

    /**
     * 使用独立调试线程启动图并读取第一次暂停后的状态。
     * 调试不写入普通会话，也不创建长期记忆抽取任务。
     *
     * @param agentId 智能体标识
     * @param userId 调试使用的长期记忆实体标识
     * @param message 本轮用户输入
     * @param memoryEntities 自定义记忆实体字段
     * @return 运行标识、检查点、当前节点和已记录轨迹
     */
    public Map<String, Object> startDebug(
            long agentId, String userId, String message, Map<String, String> memoryEntities) {
        validate(userId, "debug");
        Map<String, Object> input = prepareInput(agentId, userId, message, memoryEntities);
        String runId = UUID.randomUUID().toString().replace("-", "");
        String thread = debugThread(runId);
        initialize(input, thread, runId, runId);
        input.put("debugMode", true);
        input.put("skillAccessKeyId", 0L);
        // 使用与正式会话相同的分布式互斥，保证跨实例的校验、推进和清理不可交叉。
        RLock debugLock = lockSession(thread);
        try (ModelCallContext context = ModelCallContext.active() ? null : ModelCallContext.open(null, null, null, false)) {
            ModelCallContext.bindAgent(agentId);
            ModelCallContext.bindModelVersion((String) input.get("modelVersion"));
            debugGraph.invoke(input, config(thread));
            return debugView(runId, snapshot(thread));
        } finally {
            debugLock.unlock();
        }
    }

    /**
     * 根据运行标识读取独立调试线程的检查点和执行轨迹。
     *
     * @param runId 调试运行标识
     * @return 暂停或完成状态、检查点及节点轨迹
     */
    public Map<String, Object> debugState(String runId) {
        String thread = debugThread(runId);
        // 使用与正式会话相同的分布式互斥，保证跨实例的校验、推进和清理不可交叉。
        RLock debugLock = lockSession(thread);
        try {
            return debugView(runId, snapshot(thread));
        } finally {
            debugLock.unlock();
        }
    }

    /**
     * 核对调用方提交的检查点后，从当前调试状态恢复执行一次。
     * 检查点已变化或图已经结束时拒绝操作，避免重复执行旧步骤。
     *
     * @param runId 调试运行标识
     * @param checkpointId 调用方看到的当前检查点标识
     * @return 恢复执行后的调试状态和轨迹
     */
    public Map<String, Object> debugStep(String runId, String checkpointId) {
        String thread = debugThread(runId);
        // 使用与正式会话相同的分布式互斥，保证跨实例的校验、推进和清理不可交叉。
        RLock debugLock = lockSession(thread);
        try {
            StateSnapshot<AgentState> current = snapshot(thread);
            String actual = current.config().checkPointId().orElse("");
            if (checkpointId == null || !checkpointId.equals(actual))
                throw new IllegalArgumentException("调试状态已变化，请刷新后重试");
            if (END.equals(current.next())) throw new IllegalArgumentException("调试已经完成");
            if ("execute".equals(current.next())) throw new SecurityException("调试不允许恢复外部动作");
            try (ModelCallContext context = ModelCallContext.active() ? null : ModelCallContext.open(null, null, null, false)) {
                ModelCallContext.bindAgent(((Number) current.state().data().get("agentId")).longValue());
                ModelCallContext.bindModelVersion((String) current.state().data().get("modelVersion"));
                debugGraph.invoke(GraphInput.resume(), config(thread));
            }
            return debugView(runId, snapshot(thread));
        } finally {
            debugLock.unlock();
        }
    }

    /** 清理当前调试运行独立使用的 Redis 检查点，不影响普通对话会话。
     * @param runId 运行记录标识。
     */
    public void stopDebug(String runId) {
        String thread = debugThread(runId);
        // 使用与正式会话相同的分布式互斥，保证跨实例的校验、推进和清理不可交叉。
        RLock debugLock = lockSession(thread);
        try {
            RBucket<String> threadName =
                    redis.getBucket(keys.threadNameKey(thread), StringCodec.INSTANCE);
            String storedId = threadName.get();
            if (storedId != null) {
                saver.cleanupThread(storedId);
                threadName.delete();
            }
        } finally {
            debugLock.unlock();
        }
    }

    /**
     * 校验调试运行标识，并根据当前租户生成独立的图线程标识。
     *
     * @param runId 32 位小写十六进制调试运行标识
     * @return 包含调试前缀及必要租户前缀的线程标识
     */
    private String debugThread(String runId) {
        if (runId == null || !runId.matches("[0-9a-f]{32}"))
            throw new IllegalArgumentException("调试标识无效");
        long tenant = TenantContext.require();
        ConsoleIdentity identity = ConsoleContext.optional();
        String owner = identity == null ? "internal" : "member-" + identity.userId();
        return "v2-debug-" + tenant + "-" + owner + "-" + runId;
    }

    /**
     * 从调试图读取指定线程的当前状态快照；不存在时提示调试已停止或记录丢失。
     *
     * @param thread 调试图线程标识
     * @return 当前检查点对应的状态快照
     */
    private StateSnapshot<AgentState> snapshot(String thread) {
        Optional<StateSnapshot<AgentState>> value = debugGraph.stateOf(config(thread));
        if (value.isEmpty()) throw new IllegalArgumentException("调试记录不存在或已停止");
        Map<String, Object> data = value.get().state().data();
        if (!thread.equals(data.get("threadId")) || !"v2".equals(data.get("graphVersion")))
            throw new SecurityException("调试记录归属异常");
        // 恢复前重新读取当前挂载和权限，禁止在授权发生变化后继续执行旧计划。
        @SuppressWarnings("unchecked")
        Map<String, String> entities = (Map<String, String>) data.get("memoryEntities");
        Map<String, Object> current = prepareInput(((Number) data.get("agentId")).longValue(),
                (String) data.get("userKey"), (String) data.get("message"), entities);
        if (!receipts.configScope(current).equals(data.get("configScope")))
            throw new SecurityException("智能体配置或权限已变化，请重新启动调试");
        return value.get();
    }

    /**
     * 将 LangGraph4j 快照转换为调试面板使用的视图；下一节点为 END 时标记完成。
     *
     * @param runId 调试运行标识
     * @param snapshot 当前检查点及图状态
     * @return 状态、当前和下一节点、检查点、回答与调试轨迹
     */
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
        result.put("memoryEntities", state.getOrDefault("memoryEntities", Map.of()));
        result.put("message", state.get("message"));
        result.put("response", state.get("response"));
        result.put("trace", state.getOrDefault("debugTrace", List.of()));
        return result;
    }

    /**
     * 在会话锁内校验用户归属，并读取普通图的全部检查点历史。
     *
     * @param agentId 智能体标识
     * @param userKey 当前内部用户或记忆实体标识
     * @param sessionId 调用方会话标识
     * @return 各检查点对应的节点、下一节点和状态列表
     */
    public List<Map<String, Object>> history(long agentId, String userKey, String sessionId) {
        validate(userKey, sessionId);
        if (agents.selectById(agentId) == null) throw new IllegalArgumentException("智能体不存在或无权访问");
        String threadId = threadId(agentId, userKey, sessionId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            RLock sessionLock = lockSession(threadId);
            try {
                Optional<StateSnapshot<AgentState>> previous = ownedSession(threadId, userKey);
                if (previous.isPresent()) verifyPermissionScope(previous.get().state().data());
                for (StateSnapshot<AgentState> snapshot : graph.getStateHistory(config(threadId))) {
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("node", snapshot.node());
                    item.put("next", snapshot.next());
                    item.put("checkpointId", snapshot.config().checkPointId().orElse(""));
                    // 检查点历史可用于审计路径，不能作为获取旧确认凭据或技能指令的旁路。
                    Map<String, Object> visible = new LinkedHashMap<>(snapshot.state().data());
                    for (String hidden : List.of("toolSession", "toolConfirmation", "prepared", "requestHash", "configScope",
                            "systemPrompt", "permissionScope", "toolScope", "agentConfigHash", "modelVersion", "draft", "checkedText", "skillInput"))
                        visible.remove(hidden);
                    item.put("state", visible);
                    result.add(item);
                }
            } finally { sessionLock.unlock(); }
        }
        return result;
    }

    /**
     * 在会话锁内核对用户归属后清理该普通会话的 RedisSaver 检查点。
     *
     * @param agentId 智能体标识
     * @param userKey 当前内部用户或记忆实体标识
     * @param sessionId 调用方会话标识
     */
    public void clearHistory(long agentId, String userKey, String sessionId) {
        validate(userKey, sessionId);
        if (agents.selectById(agentId) == null) throw new IllegalArgumentException("智能体不存在或无权访问");
        String threadId = threadId(agentId, userKey, sessionId);
        synchronized (locks[Math.floorMod(threadId.hashCode(), locks.length)]) {
            RLock sessionLock = lockSession(threadId);
            try {
                Optional<StateSnapshot<AgentState>> last = ownedSession(threadId, userKey);
                if (last.isPresent() && Boolean.TRUE.equals(last.get().state().data().get("toolPending")))
                    throw new MemoryConflictException("请先取消待确认的操作，再清除会话");
                // 将回执一并清理，防止清空会话后使用旧请求号读回历史正文。
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (StateSnapshot<AgentState> item : graph.getStateHistory(config(threadId))) {
                    Object id = item.state().data().get("turnId");
                    if (id instanceof String value && seen.add(value)) receipts.clear(value);
                }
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

    /**
     * 获取指定会话的 Redis 分布式锁，对话、历史读取和清理共用该锁。
     * 最多等待 30 秒；等待被中断时恢复线程中断标志。
     *
     * @param threadId 图线程标识
     * @return 已成功获取、由调用方负责释放的锁
     */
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

    /**
     * 根据线程标识构造 LangGraph4j 运行配置，用于读取或执行对应检查点。
     *
     * @param threadId 图线程标识
     * @return 指定 threadId 的运行配置
     */
    private RunnableConfig config(String threadId) {
        return RunnableConfig.builder().threadId(threadId).build();
    }

    /**
     * 校验用户实体标识和会话标识，拒绝空会话或超过长度限制的会话标识。
     *
     * @param userKey 当前用户或记忆实体标识
     * @param sessionId 调用方会话标识
     */
    private void validate(String userKey, String sessionId) {
        MemoryEntityId.require(userKey);
        if (sessionId == null
                || sessionId.isBlank()
                || sessionId.length() > 120)
            throw new IllegalArgumentException("用户标识和会话标识不能为空且不能超过 120 字符");
    }

    /**
     * 由智能体、用户和会话生成稳定的图线程标识；非默认租户额外纳入租户标识。
     *
     * @param agentId 智能体标识
     * @param userKey 内部用户或记忆实体标识
     * @param sessionId 调用方会话标识
     * @return 带智能体前缀的线程标识
     */
    private String threadId(long agentId, String userKey, String sessionId) {
        try {
            long tenant = TenantContext.require();
            ConsoleIdentity operator = ConsoleContext.optional();
            String account = operator == null ? "" : "admin-" + operator.userId() + "\n";
            String identity = account + agentId + "\n" + userKey + "\n" + sessionId;
            if (tenant != 1) identity = tenant + "\n" + identity;
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(identity.getBytes(StandardCharsets.UTF_8));
            return "agent-" + agentId + "-" + HexFormat.of().formatHex(hash);
        } catch (Exception error) {
            throw new IllegalStateException("无法生成会话标识", error);
        }
    }

}
