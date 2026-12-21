package com.aic4j.graph;

import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.model.ModelCallContext;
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
        String query = searchQuery(state, message);
        // 同时保留原问题，避免检索改写丢掉“以前”等时间词。
        String memoryQuery = query.equals(message) ? query : boundedQuery(query + "\n" + message);
        Object nluValue = state.data().get("nlu");
        if (nluValue instanceof Map<?, ?>) {
            Object focused = ((Map<?, ?>) nluValue).get("memoryQuery");
            if (focused instanceof String && !((String) focused).isBlank()) {
                memoryQuery = (String) focused;
                // 有历史语义时保留原话中的时间词，避免只命中当前画像。
                for (String marker : new String[] {"以前", "之前", "过去", "曾经", "原来", "原先", "最初", "旧值", "历史", "previous", "formerly", "used to"})
                    if (message.toLowerCase(Locale.ROOT).contains(marker) && !memoryQuery.toLowerCase(Locale.ROOT).contains(marker))
                        memoryQuery += " " + marker;
                memoryQuery = boundedQuery(memoryQuery);
            }
        }
        String userKey = state.<String>value("userKey").orElse("");
        Object rawPlan = state.data().get("dpl");
        Map<?, ?> plan = rawPlan instanceof Map<?, ?> ? (Map<?, ?>) rawPlan : Collections.emptyMap();
        boolean useKnowledge = knowledgeId > 0 && !Boolean.FALSE.equals(plan.get("useKnowledge"));
        boolean hasMemory = number(state.data().get("memoryLibraryId")) > 0 || Boolean.TRUE.equals(state.data().get("hasMemoryMounts"));
        boolean useMemory = hasMemory && !Boolean.FALSE.equals(plan.get("useMemory"));
        boolean debug = Boolean.TRUE.equals(state.data().get("debugMode"));
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        List<?> evidence = Collections.emptyList();
        String notice = "";
        Map<String, Object> retrieval = new LinkedHashMap<String, Object>();
        retrieval.put("query", query); retrieval.put("memoryQuery", memoryQuery); retrieval.put("knowledgeStatus", "NOT_CONFIGURED");
        retrieval.put("memoryStatus", "NOT_CONFIGURED");
        // 知识节点把问题送入知识库召回流程，只把证据写回状态，不在此处生成最终回答。
        if (useKnowledge) {
            ObjectNode input = json.createObjectNode();
            input.put("knowledgeId", knowledgeId);
            input.put("queryText", query);
            input.put("candidateK", 20);
            input.put("topK", 5);
            input.put("allowSqlFallback", true);
            List<List<String>> tagGroups = ModelCallContext.knowledgeTagGroups(knowledgeId);
            if (tagGroups != null && !tagGroups.isEmpty()) input.set("tagGroups", json.valueToTree(tagGroups));
            Map<String, Object> result =
                    debug ? knowledge.recallForDebug(input) : knowledge.recall(input);
            List<Map<String, Object>> attempts = new ArrayList<Map<String, Object>>();
            attempts.add(knowledgeAttempt(query, result));
            // 追问改写没有命中时，最多再以用户原话补查一次。
            String originalQuery = boundedQuery(message);
            if ("NO_HIT".equals(result.get("resultStatus")) && !originalQuery.equals(query)) {
                input.put("queryText", originalQuery);
                Map<String, Object> original =
                        debug ? knowledge.recallForDebug(input) : knowledge.recall(input);
                attempts.add(knowledgeAttempt(originalQuery, original));
                if ("HIT".equals(original.get("resultStatus"))) result = original;
            }
            evidence = (List<?>) result.get("hits");
            notice = result.get("degradeReason") == null ? "" : String.valueOf(result.get("degradeReason"));
            retrieval.put("knowledgeStatus", result.get("resultStatus"));
            retrieval.put("knowledgeMode", result.get("recallMode"));
            retrieval.put("rerankStatus", result.getOrDefault("rerankStatus", "NOT_RUN"));
            retrieval.put("knowledgeReason", notice);
            retrieval.put("knowledgeAttempts", attempts);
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
        List<String> recalled = Collections.emptyList();
        if (useMemory) {
        try {
            Map<String, Object> memoryResult =
                    memory.recallForDebug(
                            number(state.data().get("agentId")), userKey, entities, memoryQuery);
            recalled = (List<String>) memoryResult.get("memories");
            // 普通对话只返回检索模式与降级原因；完整明细仅在调试模式展示。
            memoryStatus(memoryResult, retrieval);
            if (debug) details.put("memory", memoryResult);
        retrieval.put("memoryStatus", "READ");
        } catch (RuntimeException error) {
            retrieval.put("memoryStatus", "FAILED");
            retrieval.put("memoryReason", "长期记忆读取失败，请检查服务状态");
            if (debug) details.put("memory", Map.of("status", "FAILED", "reason", "长期记忆读取失败", "libraries", List.of(), "memories", List.of()));
        }
        } else if (debug) details.put("memory", Map.of("libraries", List.of(), "memories", List.of(), "status", "NOT_CONFIGURED"));
        Map<String, Object> updates = new LinkedHashMap<String, Object>();
        updates.put("evidence", evidence);
        updates.put("memories", recalled);
        updates.put("retrievalNotice", notice);
        updates.put("retrieval", retrieval);
        if (debug) updates.put("contextDetail", details);
        return updates;
    }

    private String searchQuery(AgentState state, String message) {
        Object plan = state.data().get("dpl");
        if (plan instanceof Map<?, ?>) {
            Object value = ((Map<?, ?>) plan).get("query");
            if (value instanceof String && !((String) value).isBlank()) return boundedQuery((String) value);
        }
        Object nlu = state.data().get("nlu");
        if (nlu instanceof Map<?, ?>) {
            Object value = ((Map<?, ?>) nlu).get("searchQuery");
            if (value instanceof String && !((String) value).isBlank()) return boundedQuery((String) value);
        }
        return boundedQuery(message);
    }

    private String boundedQuery(String value) {
        if (value.length() <= 2000) return value;
        int end = Character.isHighSurrogate(value.charAt(999)) ? 999 : 1000;
        int start = value.length() - (1999 - end);
        if (Character.isLowSurrogate(value.charAt(start))) start++;
        return value.substring(0, end) + "\n" + value.substring(start);
    }

    private void memoryStatus(Map<String, Object> result, Map<String, Object> retrieval) {
        Object libraries = result.get("libraries");
        if (!(libraries instanceof List<?>)) return;
        Set<String> modes = new LinkedHashSet<String>();
        Set<String> reasons = new LinkedHashSet<String>();
        for (Object library : (List<?>) libraries) {
            if (!(library instanceof Map<?, ?>)) continue;
            Object ranking = ((Map<?, ?>) library).get("ranking");
            if (!(ranking instanceof Map<?, ?>)) continue;
            Object mode = ((Map<?, ?>) ranking).get("mode");
            Object reason = ((Map<?, ?>) ranking).get("reason");
            if (mode instanceof String) modes.add((String) mode);
            if (reason instanceof String && (((String) reason).contains("不可用")
                    || ((String) reason).contains("尚未就绪"))) reasons.add((String) reason);
        }
        if (!modes.isEmpty()) retrieval.put("memoryMode", String.join("、", modes));
        if (!reasons.isEmpty()) retrieval.put("memoryReason", String.join("；", reasons));
    }

    private Map<String, Object> knowledgeAttempt(String query, Map<String, Object> result) {
        Map<String, Object> attempt = new LinkedHashMap<String, Object>();
        attempt.put("query", query);
        attempt.put("status", result.getOrDefault("resultStatus", "FAILED"));
        attempt.put("mode", result.getOrDefault("recallMode", "FAILED"));
        return attempt;
    }

    private long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }
}
