package com.aic4j.graph;

import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.PermissionService;
import com.aic4j.service.SkillRuntimeService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/** 按智能体和调用方权限发现技能，再调整知识及记忆检索计划。 */
@Component
public class SkillNode implements NodeAction<AgentState> {
    private final SkillRuntimeService skills;
    private final PermissionService permissions;
    public SkillNode(SkillRuntimeService skills, PermissionService permissions) { this.skills = skills; this.permissions = permissions; }

    public Map<String, Object> apply(AgentState state) {
        String requested = state.<String>value("requestedSkillCode").orElse("");
        ConsoleIdentity operator = ConsoleContext.optional();
        java.util.Set<String> granted = operator == null ? java.util.Set.of() : permissions.effective(operator);
        if (operator != null && (!granted.contains("tenant.skills.run") || !granted.contains("tenant.skills.read"))) {
            if (!requested.isBlank()) throw new SecurityException("当前成员没有技能执行权限");
            return Map.of("skill", Map.of(), "skillRunId", 0L);
        }
        long agentId = number(state.data().get("agentId"));
        long keyId = number(state.data().get("skillAccessKeyId"));
        Map<String, Object> selected = new LinkedHashMap<String, Object>(skills.select(agentId, keyId,
                state.<String>value("userKey").orElse(""), state.<String>value("message").orElse(""), requested,
                state.<String>value("requestedSkillVersion").orElse(""),
                state.<String>value("provider").orElse(""), state.<String>value("model").orElse("")));
        if (selected.isEmpty()) return Map.of("skill", Map.of(), "skillRunId", 0L);
        long runId = number(selected.get("runId"));
        try {
            skills.validateInput(runId, agentId, state.data().get("skillInput"));
            Object raw = state.data().get("dpl"); Map<String, Object> plan = new LinkedHashMap<String, Object>();
            if (raw instanceof Map<?, ?>) for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet())
                if (entry.getKey() instanceof String) plan.put((String) entry.getKey(), entry.getValue());
            boolean knowledge = Boolean.TRUE.equals(plan.get("useKnowledge"));
            boolean memory = Boolean.TRUE.equals(plan.get("useMemory"));
            String knowledgeMode = String.valueOf(selected.get("knowledgeMode"));
            String memoryMode = String.valueOf(selected.get("memoryMode"));
            if ("REQUIRE".equals(knowledgeMode)) {
                if (number(state.data().get("knowledgeId")) <= 0) throw new IllegalArgumentException("技能要求知识库，请先为智能体配置知识库");
                knowledge = true;
            } else if ("OFF".equals(knowledgeMode)) knowledge = false;
            if ("REQUIRE".equals(memoryMode)) {
                if (number(state.data().get("memoryLibraryId")) <= 0 && !Boolean.TRUE.equals(state.data().get("hasMemoryMounts")))
                    throw new IllegalArgumentException("技能要求长期记忆，请先为智能体挂载记忆库");
                memory = true;
            } else if ("OFF".equals(memoryMode)) memory = false;
            String route = knowledge || memory ? "CONTEXT" : "DIRECT";
            plan.put("useKnowledge", knowledge); plan.put("useMemory", memory); plan.put("mode", route);
            plan.put("skillCode", selected.get("code")); plan.put("reason", "执行技能并按其资源策略准备上下文");
            // 正文在执行时重新授权并加载，避免把技能全文放入检查点或第三方响应。
            selected.remove("markdown");
            return Map.of("skill", selected, "skillRunId", runId, "dpl", plan, "route", route);
        } catch (RuntimeException error) {
            skills.finish(runId, false, "技能资源准备失败"); throw error;
        }
    }

    private long number(Object value) { return value instanceof Number ? ((Number) value).longValue() : 0; }
}
