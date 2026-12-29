package com.aic4j.graph;

import com.aic4j.model.ModelCallContext;
import com.aic4j.service.SkillRuntimeService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 将一次生成或澄清提交为一条助手消息。等待工具确认不经过这里，
 * 因此执行恢复时不会把确认页上的提示当作用户历史或长期记忆。
 */
@Component
public class CommitNode implements NodeAction<AgentState> {
    private static final Pattern CITATION = Pattern.compile("\\[资料#(\\d+)\\]");
    private final SkillRuntimeService skills;

    /** @param skills 负责技能输出校验和最终运行状态登记 */
    public CommitNode(SkillRuntimeService skills) { this.skills = skills; }

    /**
     * 只提交最终文本，知识引用必须指向实际采用的证据。澄清和取消不套用技能成功输出格式。
     * @param state 已通过生成或澄清分支的状态
     * @return 最终响应、整轮历史及实际校对结果
     */
    @Override
    public Map<String, Object> apply(AgentState state) {
        Map<String, Object> data = state.data();
        String turnId = state.<String>value("turnId").orElse("");
        if (!turnId.isEmpty() && turnId.equals(data.get("committedTurnId")))
            throw new IllegalStateException("本轮已经提交，不能重复追加回答");
        long run = ((Number) data.getOrDefault("skillRunId", 0)).longValue();
        String clarification = state.<String>value("clarification").orElse("");
        String checked = state.<String>value("checkedText").orElse("");
        String draft = state.<String>value("draft").orElse("");
        String text = !clarification.isBlank() ? clarification : checked.isBlank() ? draft : checked;
        if (text.isBlank()) throw new IllegalStateException("当前轮次没有可提交的回复");
        boolean complete = clarification.isBlank();
        if (complete) {
            int count = data.get("evidence") instanceof List<?> evidence ? evidence.size() : 0;
            Matcher refs = CITATION.matcher(text);
            while (refs.find()) {
                if (refs.group(1).length() > 6 || Integer.parseInt(refs.group(1)) < 1 || Integer.parseInt(refs.group(1)) > count)
                    throw new IllegalStateException("生成的引用序号超出本轮资料范围");
            }
        }
        // 结构化内容必须校验成功后才能向流式客户端发送。普通文本可能已经在生成阶段推送。
        if (run > 0) {
            if (complete) skills.validateOutput(run, ((Number) data.get("agentId")).longValue(), text);
            skills.finish(run, complete, complete ? "技能执行完成" : "任务未完成，需要澄清或已取消");
        }
        if (ModelCallContext.streaming() && !ModelCallContext.answerSent()) {
            ModelCallContext.beginAnswer();
            ModelCallContext.emit(text);
        }
        List<Object> history = new ArrayList<>();
        if (data.get("history") instanceof List<?> saved) history.addAll(saved);
        history.add(Map.of("role", "assistant", "content", text));
        Map<String, Object> result = new LinkedHashMap<>();
        if (data.get("nlg") instanceof Map<?, ?> generated)
            for (Map.Entry<?, ?> item : generated.entrySet()) result.put(item.getKey().toString(), item.getValue());
        result.put("response", text);
        result.put("validationStatus", data.get("verify") instanceof Map<?, ?> review && review.containsKey("status")
                ? review.get("status") : "NOT_RUN");
        return Map.of("response", text, "history", history, "nlg", result, "committedTurnId", turnId,
                "prepared", Map.of(), "toolSession", "", "checkedText", "", "draft", "",
                "commit", Map.of("turnId", turnId, "status", complete ? "COMPLETED" : "CLARIFIED"));
    }
}
