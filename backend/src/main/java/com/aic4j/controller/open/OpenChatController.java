package com.aic4j.controller.open;

import com.aic4j.entity.MemoryMount;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.service.UserTokenService;
import com.aic4j.service.GraphService;
import com.aic4j.service.GraphTurn;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 第三方通过独立令牌访问指定智能体。 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenChatController {
    private final UserTokenService tokens;
    private final GraphService graph;
    private final MemoryMountMapper mounts;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param tokens 第三方用户令牌管理与认证服务。
     * @param graph LangGraph4j 图对象。
     * @param mounts 智能体记忆库挂载表，保存访问权限和实体标识配置对应的数据访问接口。
     */
    public OpenChatController(UserTokenService tokens, GraphService graph, MemoryMountMapper mounts) {
        this.tokens = tokens;
        this.graph = graph;
        this.mounts = mounts;
    }

    /**
     * 不可变数据记录，承载技能Choice相关字段。
     */
    public record SkillChoice(String code, String version, Map<String, Object> input, Boolean confirmTools) {}
    /**
     * 对话请求参数。
     */
    public record ChatRequest(
            Long agentId,
            String userKey,
            String userId,
            String sessionId,
            String message,
            Map<String, String> memoryEntities,
            SkillChoice skill,
            Boolean confirmTools,
            List<String> confirmedToolIds, String requestId) {
        /** 保留原有 Java 调用参数，布尔预确认不授予工具执行权。 */
        public ChatRequest(Long agentId, String userKey, String userId, String sessionId, String message,
                Map<String, String> memoryEntities, SkillChoice skill, Boolean confirmTools, List<String> confirmedToolIds) {
            this(agentId, userKey, userId, sessionId, message, memoryEntities, skill, confirmTools, confirmedToolIds, null);
        }
        /** 保留旧调用方的构造方式；未指定技能时按自动发现处理。
         * @param agentId 智能体标识。
         * @param userKey 当前用户或记忆实体的标识。
         * @param userId 长期记忆实体标识。
         * @param sessionId 对话会话标识。
         * @param message 当前用户输入。
         * @param memoryEntities 记忆实体字段映射。
         */
        public ChatRequest(Long agentId, String userKey, String userId, String sessionId, String message,
                Map<String, String> memoryEntities) {
            this(agentId, userKey, userId, sessionId, message, memoryEntities, null, null, null);
        }
        /**
         * 创建该组件实例并接收运行所需的依赖对象。
         * @param agentId 智能体标识。
         * @param userKey 当前用户或记忆实体的标识。
         * @param userId 长期记忆实体标识。
         * @param sessionId 对话会话标识。
         * @param message 当前用户输入。
         * @param memoryEntities 记忆实体字段映射。
         * @param skill 当前技能配置。
         */
        public ChatRequest(Long agentId, String userKey, String userId, String sessionId, String message,
                Map<String, String> memoryEntities, SkillChoice skill) {
            this(agentId, userKey, userId, sessionId, message, memoryEntities, skill, null, null);
        }
    }

    /** 校验接入凭据后调用指定智能体完成对话。
     * 接口映射：POST /api/open/v1/chat。
     *
     * @param authorization 调用方身份凭证。
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/chat")
    public Map<String, Object> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody ChatRequest input) {
        // 防止把图状态、个人记忆、凭据作用域或推理细节序列化到开放接口。
        return publicResult(invoke(authorization, input));
    }

    /**
     * 核实接入方身份并按令牌主体重新构造记忆实体，外部不能直接指定内部主体。
     *
     * @param authorization 用户访问令牌
     * @param input 本轮对话和可选的技能、请求编号
     * @return 图的完整运行结果，仅限本控制器内部使用
     */
    private Map<String, Object> invoke(String authorization, ChatRequest input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        UserTokenService.Identity identity = tokens.authenticate(authorization, input.agentId());
        validateUser(input.userId(), identity.externalId());
        validateUser(input.userKey(), identity.externalId());
        Map<String, String> entities = new LinkedHashMap<String, String>();
        if (input.memoryEntities() != null) {
            if (input.memoryEntities().size() > 30) throw new IllegalArgumentException("记忆实体字段不能超过 30 个");
            for (Map.Entry<String, String> entry : input.memoryEntities().entrySet()) {
                if (entry.getKey() == null || !entry.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}"))
                    throw new IllegalArgumentException("记忆实体字段格式无效");
                validateUser(entry.getValue(), identity.externalId());
                if (entry.getValue() == null || entry.getValue().isBlank()) throw new SecurityException("记忆实体必须与用户令牌一致");
                entities.put(entry.getKey(), identity.subjectId());
            }
        }
        // 自定义实体字段也绑定当前用户，不能用其他人的标识覆盖。
        for (MemoryMount mount : mounts.selectList(new QueryWrapper<MemoryMount>().eq("agent_id", input.agentId())))
            if (mount.entityIdField != null && !mount.entityIdField.isBlank())
                entities.put(mount.entityIdField, identity.subjectId());
        if (input.requestId() != null)
            return graph.run(new GraphTurn(input.agentId(), identity.subjectId(), input.sessionId(), input.message(), entities,
                    identity.externalId(), Map.of(), Map.of(), null, false, identity.accessKeyId(),
                    input.skill() == null ? null : input.skill().code(), input.skill() == null ? null : input.skill().version(),
                    input.skill() == null ? null : input.skill().input(), input.requestId(), null, false));
        boolean confirmed = input.confirmTools() != null ? Boolean.TRUE.equals(input.confirmTools())
                : input.skill() != null && Boolean.TRUE.equals(input.skill().confirmTools());
        if (input.confirmTools() != null || input.confirmedToolIds() != null)
            return graph.chatExternal(input.agentId(), identity.subjectId(), input.sessionId(), input.message(),
                    entities, identity.externalId(), identity.accessKeyId(), input.skill() == null ? null : input.skill().code(),
                    input.skill() == null ? null : input.skill().version(), input.skill() == null ? null : input.skill().input(),
                    confirmed, input.confirmedToolIds());
        return graph.chatExternal(
                input.agentId(),
                identity.subjectId(),
                input.sessionId(),
                input.message(),
                entities,
                identity.externalId(), identity.accessKeyId(), input.skill() == null ? null : input.skill().code(),
                input.skill() == null ? null : input.skill().version(), input.skill() == null ? null : input.skill().input(),
                confirmed);
    }

    /** 第三方请求不能自行提交内部主体或接入凭据编号。 */
    public record Approval(long agentId, String sessionId, String userId, String checkpointId, String token, Boolean approved) {}

    /** 恢复当前用户的待确认页面，不传递原始工具会话。 */
    @PostMapping("/pending")
    public Map<String, Object> pending(@RequestHeader("Authorization") String auth, @RequestBody Approval body) {
        return publicResult(decide(auth, body, null));
    }

    /** 用户令牌、凭据授权与主体关系每次恢复时都需要重新验证。 */
    @PostMapping("/confirm")
    public Map<String, Object> confirm(@RequestHeader("Authorization") String auth, @RequestBody Approval body) {
        if (body.approved() == null) throw new IllegalArgumentException("请选择确认或取消");
        return publicResult(decide(auth, body, body.approved()));
    }

    /** 授权实体取自令牌，避免将前端提供的外部 ID 当成内部主体。 */
    /**
     * 生成开放接口的最小响应。三条入口和回执重放使用同一个白名单，
     * 后续节点新增字段也不会自动进入第三方响应。
     *
     * @param raw 服务端内部结果
     * @return 最终正文、公开引用、确认凭据或当前主体可查询的任务编号
     */
    private Map<String, Object> publicResult(Map<String, Object> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String name : List.of("status", "requestId", "response", "confirmation"))
            if (raw.containsKey(name)) result.put(name, raw.get(name));
        // 保持引用次序，编号与生成时的资料列表一一对应。内部地址、片段原文和向量分数不对外返回。
        if (raw.get("evidence") instanceof List<?> evidence) {
            List<Map<String, Object>> citations = new java.util.ArrayList<>();
            for (Object item : evidence) {
                Map<String, Object> source = new LinkedHashMap<>();
                source.put("index", citations.size() + 1);
                if (item instanceof Map<?, ?> hit)
                    for (String field : List.of("title", "versionId", "page", "pageStart", "pageEnd"))
                        if (hit.get(field) instanceof String || hit.get(field) instanceof Number)
                            source.put(field, hit.get(field));
                citations.add(source);
            }
            result.put("evidence", citations);
        }
        // 查询任务时仍须重新认证并核验主体、记忆库和接入方。
        if (raw.get("memoryWrite") instanceof Map<?, ?> write && write.get("status") instanceof String status) {
            List<Map<String, Object>> tasks = new java.util.ArrayList<>();
            if (write.get("tasks") instanceof List<?> items)
                for (Object item : items) {
                    if (!(item instanceof Map<?, ?> task) || !(task.get("taskId") instanceof Number id)) continue;
                    Map<String, Object> visible = new LinkedHashMap<>();
                    visible.put("taskId", id);
                    if (task.get("libraryId") instanceof Number library) visible.put("libraryId", library);
                    tasks.add(visible);
                }
            result.put("memoryWrite", Map.of("status", status, "tasks", tasks));
        }
        return result;
    }

    /** 使用当前令牌重新解析挂载，再由图服务比对待办的会话与检查点。 */
    private Map<String, Object> decide(String auth, Approval body, Boolean approved) {
        UserTokenService.Identity identity = tokens.authenticate(auth, body.agentId());
        validateUser(body.userId(), identity.externalId());
        Map<String, String> entities = new LinkedHashMap<>();
        for (MemoryMount mount : mounts.selectList(new QueryWrapper<MemoryMount>().eq("agent_id", body.agentId())))
            if (mount.entityIdField != null && !mount.entityIdField.isBlank())
                entities.put(mount.entityIdField, identity.subjectId());
        return graph.run(new GraphTurn(body.agentId(), identity.subjectId(), body.sessionId(), null, entities,
                identity.externalId(), Map.of(), Map.of(), null, false, identity.accessKeyId(), null, null,
                null, null, new GraphTurn.Decision(body.checkpointId(), body.token(), approved), false));
    }

    /**
     * 判断用户是否满足当前处理条件。
     * @param supplied supplied文本值。
     * @param expected 预期文本值。
     */
    private void validateUser(String supplied, String expected) {
        if (supplied != null && !supplied.isBlank() && !supplied.equals(expected))
            throw new SecurityException("请求用户与用户令牌不一致");
    }
}
