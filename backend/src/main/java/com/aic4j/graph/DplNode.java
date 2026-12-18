package com.aic4j.graph;

import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/** DPL 根据智能体配置决定是否需要准备上下文。 */
@Component
public class DplNode implements NodeAction<AgentState> {
    /** 根据智能体绑定的知识库和记忆库生成路由计划，决定进入上下文或直接回答分支。 */
    public Map<String, Object> apply(AgentState state) {
        boolean knowledge = number(state.data().get("knowledgeId")) > 0;
        boolean memory =
                number(state.data().get("memoryLibraryId")) > 0
                        || Boolean.TRUE.equals(state.data().get("hasMemoryMounts"));
        String mode = knowledge || memory ? "CONTEXT" : "DIRECT";
        String query = state.<String>value("message").orElse("");
        Object understanding = state.data().get("nlu");
        if (understanding instanceof Map<?, ?>) {
            Object rewritten = ((Map<?, ?>) understanding).get("searchQuery");
            if (rewritten instanceof String && !((String) rewritten).isBlank()) query = (String) rewritten;
        }
        Map<String, Object> plan =
                Map.of(
                        "mode",
                        mode,
                        "useKnowledge",
                        knowledge,
                        "useMemory",
                        memory,
                        "query",
                        query,
                        "reason",
                        knowledge || memory ? "依据已绑定资源准备上下文" : "未绑定知识库或记忆库",
                        "retrieval",
                        "向量召回、重排序或文本召回");
        // 清空上一轮结果，避免直接回答时带入旧证据。
        return Map.of("dpl", plan, "route", mode, "evidence", List.of(), "memories", List.of(),
                "retrievalNotice", "", "retrieval", Map.of("knowledgeStatus", "NOT_CONFIGURED", "memoryStatus", "NOT_CONFIGURED"));
    }

    private long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }
}
