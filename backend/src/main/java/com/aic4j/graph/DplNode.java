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
        String message = state.<String>value("message").orElse("");
        boolean personal = personalQuestion(message);
        boolean document = documentQuestion(message);
        // 只有意图明确时才缩小范围；混合问题和不确定问题同时保留两类资源。
        if (personal && !document && onlyPersonalQuestion(message)) knowledge = false;
        if (document && !personal) memory = false;
        // 明确的表格统计不读取个人记忆，查询只能覆盖授权的已发布快照。
        if (RagTableQueryPlanner.explicitQuestion(message)) {
            knowledge = number(state.data().get("knowledgeId")) > 0;
            memory = false;
        }
        String mode = knowledge || memory ? "CONTEXT" : "DIRECT";
        String query = message;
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
                        knowledge && memory ? "同时查询知识与长期记忆"
                                : knowledge ? "查询知识库" : memory ? "查询长期记忆" : "无需检索，直接回答",
                        "retrieval",
                        "向量召回、重排序或文本召回");
        // 清空上一轮结果，避免直接回答时带入旧证据。
        return Map.of("dpl", plan, "route", mode, "evidence", List.of(), "memories", List.of(),
                "retrievalNotice", "", "retrieval", Map.of("knowledgeStatus", "NOT_CONFIGURED", "memoryStatus", "NOT_CONFIGURED"));
    }

    private long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }

    private boolean personalQuestion(String message) {
        return message.matches("(?s).*(我的|我以前|我之前|我曾经|我(?:现在|目前|当前|原来|原先)?(?:喜欢|偏好|说过|计划|习惯)|记得我|了解我|关于我|用户的偏好).*");
    }

    /** 仅对以个人问题开头且没有其他分句的问题关闭知识检索。 */
    private boolean onlyPersonalQuestion(String message) {
        String value = message.trim();
        if (!value.matches("(?s)^(请问|请告诉我)?(我的|我以前|我之前|我曾经|我(?:现在|目前|当前|原来|原先)?(?:喜欢|偏好|说过|计划|习惯)|记得我|了解我|关于我|用户的偏好).*")) return false;
        int parts = 0;
        for (String part : value.split("[，,。！？!?；;\\n]+")) if (!part.isBlank()) parts++;
        return parts <= 1;
    }

    private boolean documentQuestion(String message) {
        return message.matches("(?s).*(书中|书里|这本书|那本书|文档|知识库|资料|原文|章节|第[一二三四五六七八九十0-9]+章).*");
    }
}
