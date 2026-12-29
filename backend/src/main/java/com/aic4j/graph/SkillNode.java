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

/**
 * 技能执行前的准备节点：按智能体绑定和调用方权限选择技能，再应用技能的资源策略。
 * 技能正文在执行阶段重新授权后加载，不作为本节点的状态返回值保存到检查点。
 */
@Component
public class SkillNode implements NodeAction<AgentState> {
    private final SkillRuntimeService skills;
    private final PermissionService permissions;
    /**
     * 创建技能节点，并注入技能运行服务与管理端权限服务。
     *
     * @param skills 负责选择技能、校验输入及结束失败运行记录的服务
     * @param permissions 用于检查当前管理端成员技能读取和运行权限的服务
     */
    public SkillNode(SkillRuntimeService skills, PermissionService permissions) { this.skills = skills; this.permissions = permissions; }

    /**
     * 选择显式指定或语义规划选中的技能，并根据技能配置调整知识、记忆和工具计划。
     * 如果技能要求的资源未绑定或当前调用方无权访问，结束本次技能运行并抛出异常。
     *
     * @param state 包含技能选择、调用方身份、资源绑定、DPL 计划和用户输入的图状态
     * @return 选中技能的非正文信息、运行标识、修正后的 DPL 计划和检索路由；未选择时返回空技能
     */
    public Map<String, Object> apply(AgentState state) {
        String requested = state.<String>value("requestedSkillCode").orElse("");
        Object rawPlan = state.data().get("dpl");
        Map<?, ?> originalPlan = rawPlan instanceof Map<?, ?> ? (Map<?, ?>) rawPlan : Map.of();
        Object rawCode = originalPlan.get("skillCode");
        String planned = rawCode instanceof String ? (String) rawCode : "";
        // 没有显式指定或语义规划时不自动触发技能，避免普通聊天被关键词误触发。
        if (requested.isBlank() && planned.isBlank()) return Map.of("skill", Map.of(), "skillRunId", 0L);
        // 管理端成员需同时拥有技能读取和运行权限；显式请求无权限时报错。
        ConsoleIdentity operator = ConsoleContext.optional();
        java.util.Set<String> granted = operator == null ? java.util.Set.of() : permissions.effective(operator);
        if (operator != null && (!granted.contains("tenant.skills.run") || !granted.contains("tenant.skills.read"))) {
            if (!requested.isBlank()) throw new SecurityException("当前成员没有技能执行权限");
            return Map.of("skill", Map.of(), "skillRunId", 0L);
        }
        long agentId = number(state.data().get("agentId"));
        long keyId = number(state.data().get("skillAccessKeyId"));
        Map<String, Object> chosen;
        // 显式指定技能优先，否则使用规划器给出的技能编码；选择过程仍由服务校验授权。
        if (!requested.isBlank()) {
            chosen = skills.select(agentId, keyId, state.<String>value("userKey").orElse(""),
                    state.<String>value("message").orElse(""), requested,
                    state.<String>value("requestedSkillVersion").orElse(""),
                    state.<String>value("provider").orElse(""), state.<String>value("model").orElse(""));
        } else {
            chosen = skills.selectPlanned(agentId, keyId, state.<String>value("userKey").orElse(""),
                    state.<String>value("message").orElse(""), planned,
                    state.<String>value("provider").orElse(""), state.<String>value("model").orElse(""));
        }
        Map<String, Object> selected = new LinkedHashMap<String, Object>(chosen);
        if (selected.isEmpty()) return Map.of("skill", Map.of(), "skillRunId", 0L);
        long runId = number(selected.get("runId"));
        try {
            // 在调整资源计划前先校验技能输入；失败会进入下方 catch 并结束运行记录。
            skills.validateInput(runId, agentId, state.data().get("skillInput"));
            Object raw = state.data().get("dpl"); Map<String, Object> plan = new LinkedHashMap<String, Object>();
            if (raw instanceof Map<?, ?>) for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet())
                if (entry.getKey() instanceof String) plan.put((String) entry.getKey(), entry.getValue());
            boolean knowledge = Boolean.TRUE.equals(plan.get("useKnowledge"));
            boolean memory = Boolean.TRUE.equals(plan.get("useMemory"));
            String knowledgeMode = String.valueOf(selected.get("knowledgeMode"));
            String memoryMode = String.valueOf(selected.get("memoryMode"));
            // REQUIRE 强制使用已授权资源；OFF 关闭该资源；其他模式沿用原 DPL 决定。
            if ("REQUIRE".equals(knowledgeMode)) {
                if (number(state.data().get("knowledgeId")) <= 0) throw new IllegalArgumentException("技能要求知识库，请先为智能体配置知识库");
                if ("UNAVAILABLE".equals(plan.get("knowledgeStatus"))) throw new SecurityException("当前调用方不能使用技能要求的知识库");
                knowledge = true;
                // REQUIRE 只能要求检索，不能绕过个人信息保护；无法拆分时交由观察节点澄清。
                if ("v2".equals(state.data().get("graphVersion")))
                    plan.put("query", DplNode.knowledgeQuery(state, plan.get("query"), !memory && !"REQUIRE".equals(memoryMode)));
                else if (!(plan.get("query") instanceof String) || ((String) plan.get("query")).isBlank())
                    plan.put("query", bounded(state.<String>value("message").orElse("")));
            } else if ("OFF".equals(knowledgeMode)) knowledge = false;
            if ("REQUIRE".equals(memoryMode)) {
                if (number(state.data().get("memoryLibraryId")) <= 0 && !Boolean.TRUE.equals(state.data().get("hasMemoryMounts")))
                    throw new IllegalArgumentException("技能要求长期记忆，请先为智能体挂载记忆库");
                if ("UNAVAILABLE".equals(plan.get("memoryStatus"))) throw new SecurityException("当前调用方不能使用技能要求的记忆库");
                memory = true;
                if (!(plan.get("memoryQuery") instanceof String) || ((String) plan.get("memoryQuery")).isBlank())
                    plan.put("memoryQuery", bounded(state.<String>value("message").orElse("")));
            } else if ("OFF".equals(memoryMode)) memory = false;
            // 根据应用技能策略后的结果重新确定是否进入 CONTEXT 节点。
            String route = knowledge || memory ? "CONTEXT" : "DIRECT";
            // 技能只能使用版本授权的工具，不能把智能体上的其他插件带入技能执行。
            Object rawTools = plan.get("toolIds"); Object allowedTools = selected.get("toolIds");
            if (rawTools instanceof java.util.List<?> && allowedTools instanceof java.util.List<?>) {
                java.util.List<String> retained = new java.util.ArrayList<String>();
                for (Object tool : (java.util.List<?>) rawTools)
                    if (tool instanceof String && ((java.util.List<?>) allowedTools).contains(tool)) retained.add((String) tool);
                plan.put("toolIds", retained);
                Object rawPlanned = plan.get("plannedTools");
                if (rawPlanned instanceof java.util.List<?>) {
                    java.util.List<Object> retainedDetails = new java.util.ArrayList<Object>();
                    for (Object item : (java.util.List<?>) rawPlanned)
                        if (item instanceof Map<?, ?> && retained.contains(((Map<?, ?>) item).get("toolId"))) retainedDetails.add(item);
                    plan.put("plannedTools", retainedDetails);
                }
                // 重新检查保留下来的工具是否全部在用户确认的范围中。
                boolean confirmed = !"v2".equals(state.data().get("graphVersion"))
                        && Boolean.TRUE.equals(state.data().get("skillToolsConfirmed"));
                if (confirmed && Boolean.TRUE.equals(state.data().get("confirmToolScopeProvided"))) {
                    Object approved = state.data().get("confirmedToolIds");
                    confirmed = approved instanceof java.util.List<?> && ((java.util.List<?>) approved).containsAll(retained);
                }
                plan.put("toolsConfirmed", confirmed);
                plan.put("toolStatus", retained.isEmpty() ? "NOT_REQUIRED" : confirmed ? "AUTHORIZED" : "NEEDS_CONFIRMATION");
            }
            plan.put("useKnowledge", knowledge); plan.put("useMemory", memory); plan.put("mode", route);
            plan.put("knowledgeRequired", "REQUIRE".equals(knowledgeMode));
            plan.put("memoryRequired", "REQUIRE".equals(memoryMode));
            if ("MEMORY_FIRST".equals(plan.get("dependency"))
                    && (!knowledge || !memory && !"USER_TITLE".equals(plan.get("documentSource"))))
                throw new IllegalArgumentException("技能资源策略不允许先定位再查资料，请直接指定文档");
            plan.put("skillCode", selected.get("code")); plan.put("reason", "执行技能并按其资源策略准备上下文");
            // 正文在执行时重新授权并加载，避免把技能全文放入检查点或第三方响应。
            selected.remove("markdown");
            return Map.of("skill", selected, "skillRunId", runId, "dpl", plan, "route", route);
        } catch (RuntimeException error) {
            // 资源准备失败时留下失败结果，再把异常交给上层处理。
            skills.finish(runId, false, "技能资源准备失败"); throw error;
        }
    }

    /**
     * 将兜底检索词限制为最多 2000 个 UTF-16 字符。
     *
     * @param value 本轮用户原始消息
     * @return 超长时返回前 2000 个字符，否则返回原文
     */
    private String bounded(String value) { return value.length() <= 2000 ? value : value.substring(0, 2000); }
    /**
     * 安全读取技能运行、资源或调用方的数字标识。
     *
     * @param value 图状态中的原始值
     * @return Number 对应的 long 值；其他类型或 null 返回 0
     */
    private long number(Object value) { return value instanceof Number ? ((Number) value).longValue() : 0; }
}
