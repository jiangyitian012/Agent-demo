package com.aic4j.service.impl.conversation;

import com.aic4j.entity.Agent;
import com.aic4j.entity.AgentContextOptions;
import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.GraphPolicy;
import com.aic4j.entity.ModelConfig;
import com.aic4j.entity.ModelRoute;
import com.aic4j.entity.Prompt;
import com.aic4j.mapper.AgentContextOptionsMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.GraphPolicyMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.mapper.PromptMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.GraphTurn;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.PermissionService;
import com.aic4j.service.impl.memory.MemoryEntityId;
import com.aic4j.service.impl.tool.ToolDirectory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * 将已鉴权的请求及当前配置组装为 LangGraph4j 的起始状态。
 * <p>
 * 普通问答、确认恢复和调试每次都重读配置，防止旧检查点替代当前的授权与实体绑定。
 * 本类只准备数据，锁、检查点和模型执行由图服务控制。
 */
@Component
final class GraphInputAssembler {
    private final AgentMapper agents;
    private final GraphPolicyMapper policies;
    private final TurnReceipts receipts;
    private final AgentOptionsMapper options;
    private final AgentContextOptionsMapper contextOptions;
    private final PromptMapper prompts;
    private final ModelConfigMapper modelConfigs;
    private final ToolDirectory toolDirectory;
    private final MemoryManagementService memory;
    private final PermissionService permissions;

    /**
     * @param agents 当前租户智能体
     * @param policies 回答审查策略
     * @param receipts 生成与历史检查点兼容的配置摘要
     * @param options 短期记忆轮数
     * @param contextOptions 历史归档策略
     * @param prompts 系统提示词
     * @param modelConfigs 绑定模型的路由及版本
     * @param toolDirectory 工具权限快照
     * @param memory 智能体挂载的记忆库
     * @param permissions 管理端有效权限
     */
    GraphInputAssembler(AgentMapper agents, GraphPolicyMapper policies, TurnReceipts receipts,
            AgentOptionsMapper options, AgentContextOptionsMapper contextOptions, PromptMapper prompts,
            ModelConfigMapper modelConfigs, ToolDirectory toolDirectory, MemoryManagementService memory,
            PermissionService permissions) {
        this.agents = agents;
        this.policies = policies;
        this.receipts = receipts;
        this.options = options;
        this.contextOptions = contextOptions;
        this.prompts = prompts;
        this.modelConfigs = modelConfigs;
        this.toolDirectory = toolDirectory;
        this.memory = memory;
        this.permissions = permissions;
    }

    /**
     * 为单步调试准备控制台输入，调试线程编号由调用方负责生成或恢复。
     *
     * @param agentId 已授权的智能体
     * @param userKey 内部用户标识
     * @param message 当前调试问题
     * @param entities 记忆实体字段
     * @return 与正常问答相同的初始状态
     */
    Map<String, Object> debug(long agentId, String userKey, String message, Map<String, String> entities) {
        return assemble(GraphTurn.console(agentId, userKey, null, message, entities, null, null, null));
    }

    /**
     * 加载本轮配置。审批请求没有新问题，校验时使用固定占位语，真实问题仍从检查点恢复。
     *
     * @param turn 由控制器和服务端构建的调用上下文
     * @return 图的初始状态，用于与旧授权摘要比对
     * @throws IllegalArgumentException 消息、实体、智能体或模板变量无效
     * @throws SecurityException 兼容调用尝试更换绑定模型
     */
    Map<String, Object> assemble(GraphTurn turn) {
        // 1. 校验来源，身份字段不能覆盖认证主体。
        long agentId = turn.agentId();
        String userKey = turn.userKey();
        String message = turn.decision() == null ? turn.message() : "查看当前动作";
        Map<String, String> normalizedEntities = normalize(userKey, turn.memoryEntities(), turn.libraries());
        if (message == null || message.isBlank() || message.length() > 8000) {
            throw new IllegalArgumentException("消息长度应为 1 至 8000 字符");
        }
        Agent agent = agents.selectById(agentId);
        if (agent == null) {
            throw new IllegalArgumentException("智能体不存在");
        }

        // 2. 读取当前配置。短期轮次与长期记忆挂载独立生效。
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
        input.put("knowledgeId", agent.knowledgeId == null ? 0 : agent.knowledgeId);
        input.put("memoryLibraryId", agent.memoryLibraryId == null ? 0 : agent.memoryLibraryId);

        // 3. 摘要字段次序影响历史断点兼容性，禁止放入密钥明文。
        bindModel(input, agent, turn.modelId());
        input.put("agentConfigHash", receipts.digest(java.util.Arrays.asList(agent, prompt, mounted, turn.variables(),
                input.get("modelVersion"))));
        input.put("systemPrompt", renderPrompt(prompt, turn.variables(), turn.displayUserId(), message));
        return input;
    }

    /**
     * 普通字段与逐库字段分别限额。保留标识大小写，兼容入口的空库绑定表示跳过该库。
     *
     * @param userKey 经过身份映射的内部主体
     * @param fields 普通实体字段
     * @param libraries 服务端按库核准的实体
     * @return 新建的实体映射，不修改调用方提交的数据
     * @throws IllegalArgumentException 字段越界、保留前缀或试图覆盖当前主体
     */
    private Map<String, String> normalize(String userKey, Map<String, String> fields, Map<String, String> libraries) {
        Map<String, String> values = new LinkedHashMap<>();
        if (fields != null) {
            if (fields.size() > 30) {
                throw new IllegalArgumentException("记忆实体字段不能超过 30 个");
            }
            for (Map.Entry<String, String> field : fields.entrySet()) {
                String name = field.getKey();
                String value = field.getValue();
                if (name == null || !name.matches("[A-Za-z][A-Za-z0-9_]{0,63}")
                        || value == null || value.isBlank() || value.length() > 120) {
                    throw new IllegalArgumentException("记忆实体字段或标识格式无效");
                }
                if (name.startsWith(MemoryEntityId.LIBRARY_PREFIX)) {
                    throw new IllegalArgumentException("记忆实体字段不能使用系统保留前缀");
                }
                boolean identityField = "userId".equals(name) || "external_user_id".equals(name);
                if (identityField && !userKey.equals(value)) {
                    throw new IllegalArgumentException("记忆用户标识必须与当前用户一致");
                }
                values.put(name, MemoryEntityId.require(value));
            }
        }
        if (libraries == null) {
            return values;
        }
        if (libraries.size() > 30) {
            throw new IllegalArgumentException("记忆库数量不能超过 30");
        }
        for (Map.Entry<String, String> library : libraries.entrySet()) {
            String id = library.getKey();
            String entity = library.getValue();
            if (id == null || !id.matches("[0-9]{1,19}") || entity == null || entity.length() > 120) {
                throw new IllegalArgumentException("记忆库实体绑定无效");
            }
            values.put(MemoryEntityId.LIBRARY_PREFIX + id, entity);
        }
        return values;
    }

    /**
     * 兼容接口只能核对已绑定的模型，禁止通过修改名称切换出站目标。
     *
     * @param input 本轮图状态
     * @param agent 当前智能体
     * @param modelId 可选的兼容接口模型名称
     * @throws SecurityException 模型名称与智能体不一致
     */
    private void bindModel(Map<String, Object> input, Agent agent, String modelId) {
        if (modelId != null && !modelId.isBlank() && !modelId.equals(agent.model)) {
            throw new SecurityException("接入凭据只允许使用智能体绑定的模型");
        }
        boolean demo = "DEMO".equals(agent.provider);
        ModelConfig config = demo ? null : modelConfigs.findByProviderAndModel(agent.provider, agent.model);
        ModelRoute route = config == null ? null : config.route;
        String engine = demo ? "DEMO" : "DIRECT";
        if (route != null) {
            engine = route.engine;
        }
        input.put("provider", agent.provider);
        input.put("model", agent.model);
        input.put("modelVersion", receipts.modelVersion(config));
        input.put("modelEngine", engine);
        input.put("modelToolsEnabled", route == null || Boolean.TRUE.equals(route.toolsEnabled));
    }

    /**
     * 先替换允许自定义的模板变量，最后再填入服务端确定的用户和问题。
     *
     * @param prompt 绑定的系统提示词，未绑定时使用默认值
     * @param variables 兼容调用的变量，最多十个
     * @param displayUserId 对外展示的标识，不能用于记忆查询
     * @param message 本轮问题
     * @return 模板替换后的提示词
     * @throws IllegalArgumentException 变量超限或覆盖系统保留变量
     */
    private String renderPrompt(Prompt prompt, Map<String, String> variables, String displayUserId, String message) {
        String result = prompt == null ? "你是一个严谨的 AI 助手。" : prompt.content;
        if (variables != null) {
            if (variables.size() > 10) {
                throw new IllegalArgumentException("提示词变量不能超过 10 个");
            }
            for (Map.Entry<String, String> variable : variables.entrySet()) {
                String name = variable.getKey();
                String value = variable.getValue();
                if (name == null || !name.matches("[A-Za-z][A-Za-z0-9_]{0,63}") || value == null
                        || value.length() > 2000 || "user_key".equals(name) || "message".equals(name)) {
                    throw new IllegalArgumentException("提示词变量格式无效");
                }
                result = result.replace("{{" + name + "}}", value);
            }
        }
        return result.replace("{{user_key}}", displayUserId).replace("{{message}}", message);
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
            String libraryId = String.valueOf(mount.get("libraryId"));
            String field = Objects.toString(mount.get("entityIdField"), "");
            String entity = MemoryEntityId.resolve(libraryId, field, userKey, entities);
            result.put(libraryId, Objects.toString(entity, ""));
        }
        if (mounted.isEmpty() && agent.memoryLibraryId != null) {
            String libraryId = String.valueOf(agent.memoryLibraryId);
            String entity = MemoryEntityId.resolve(libraryId, null, userKey, entities);
            result.put(libraryId, Objects.toString(entity, ""));
        }
        return result;
    }
}
