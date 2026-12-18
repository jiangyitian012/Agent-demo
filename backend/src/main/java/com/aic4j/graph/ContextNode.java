package com.aic4j.graph;

import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/** 根据策略节点决定的资源检索知识和记忆。 */
@Component
public class ContextNode implements NodeAction<AgentState> {
    private final KnowledgeManagementService knowledge;
    private final MemoryManagementService memory;
    private final ObjectMapper json;

    public ContextNode(
            KnowledgeManagementService knowledge,
            MemoryManagementService memory,
            ObjectMapper json) {
        this.knowledge = knowledge;
        this.memory = memory;
        this.json = json;
    }

    /** 按 DPL 计划检索知识和用户长期记忆，再将两类证据写回共享 State。 */
    public Map<String, Object> apply(AgentState state) {
        long knowledgeId = number(state.data().get("knowledgeId"));
        String message = state.<String>value("message").orElse("");
        String userKey = state.<String>value("userKey").orElse("");
        boolean debug = Boolean.TRUE.equals(state.data().get("debugMode"));
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        List<?> evidence = Collections.emptyList();
        String notice = "";
        // 知识节点把问题送入知识库召回流程，只把证据写回状态，不在此处生成最终回答。
        if (knowledgeId > 0) {
            ObjectNode input = json.createObjectNode();
            input.put("knowledgeId", knowledgeId);
            input.put("queryText", message);
            input.put("candidateK", 20);
            input.put("topK", 5);
            input.put("allowSqlFallback", true);
            Map<String, Object> result =
                    debug ? knowledge.recallForDebug(input) : knowledge.recall(input);
            evidence = (List<?>) result.get("hits");
            notice = String.valueOf(result.get("degradeReason"));
            if (debug) details.put("knowledge", result.get("detail"));
        } else if (debug) {
            details.put("knowledge", Map.of("status", "NOT_CONFIGURED", "reason", "智能体未绑定知识库"));
        }
        // 记忆读取同时使用 userKey 与实体条件，避免不同用户的长期记忆互相串用。
        Map<String, String> entities = new LinkedHashMap<String, String>();
        Object rawEntities = state.data().get("memoryEntities");
        if (rawEntities instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) rawEntities).entrySet()) {
                if (entry.getKey() instanceof String && entry.getValue() instanceof String)
                    entities.put((String) entry.getKey(), (String) entry.getValue());
            }
        }
        List<String> recalled;
        if (debug) {
            Map<String, Object> memoryResult =
                    memory.recallForDebug(
                            number(state.data().get("agentId")), userKey, entities, message);
            recalled = (List<String>) memoryResult.get("memories");
            details.put("memory", memoryResult);
        } else
            recalled =
                    memory.recall(number(state.data().get("agentId")), userKey, entities, message);
        Map<String, Object> updates = new LinkedHashMap<String, Object>();
        updates.put("evidence", evidence);
        updates.put("memories", recalled);
        updates.put("retrievalNotice", notice);
        if (debug) updates.put("contextDetail", details);
        return updates;
    }

    private long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }
}
