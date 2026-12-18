package com.aic4j.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/** DST 节点维护当前会话的最近消息，历史从 Redis 检查点恢复。 */
@Component
public class DstNode implements NodeAction<AgentState> {
    /** 恢复最近会话历史与槽位，并把本轮 NLU 实体合并进对话状态。 */
    public Map<String, Object> apply(AgentState state) {
        List<Map<String, String>> history = new ArrayList<Map<String, String>>();
        Object saved = state.data().get("history");
        if (saved instanceof List<?>) {
            for (Object entry : (List<?>) saved) {
                if (entry instanceof Map<?, ?>) {
                    Map<?, ?> item = (Map<?, ?>) entry;
                    history.add(
                            Map.of(
                                    "role",
                                    String.valueOf(item.get("role")),
                                    "content",
                                    String.valueOf(item.get("content"))));
                }
            }
        }
        int turns = Math.max(0, Math.min(30, state.<Integer>value("historyTurns").orElse(6)));
        while (history.size() > turns * 2) history.remove(0);
        history.add(Map.of("role", "user", "content", state.<String>value("message").orElse("")));
        Map<String, String> slots = new LinkedHashMap<String, String>();
        List<Map<String, String>> slotTurns = new ArrayList<Map<String, String>>();
        Object savedSlots = state.data().get("slotTurns");
        if (savedSlots instanceof List<?>) {
            for (Object entry : (List<?>) savedSlots) {
                Map<String, String> values = new LinkedHashMap<String, String>();
                copyStrings(entry, values);
                slotTurns.add(values);
            }
        }
        while (slotTurns.size() > turns) slotTurns.remove(0);
        for (Map<String, String> previous : slotTurns) slots.putAll(previous);
        Object understanding = state.data().get("nlu");
        Map<String, String> currentSlots = new LinkedHashMap<String, String>();
        if (understanding instanceof Map<?, ?>)
            copyStrings(((Map<?, ?>) understanding).get("entities"), currentSlots);
        slots.putAll(currentSlots);
        slotTurns.add(currentSlots);
        int turn = state.<Integer>value("turn").orElse(0);
        return Map.of(
                "history",
                history,
                "turn",
                turn + 1,
                "slots",
                slots,
                "slotTurns",
                slotTurns,
                "dst",
                Map.of(
                        "turn",
                        turn + 1,
                        "historySize",
                        history.size(),
                        "historyTurns",
                        turns,
                        "slots",
                        slots,
                        "description",
                        "恢复会话历史并加入本轮输入"));
    }

    private void copyStrings(Object input, Map<String, String> target) {
        if (!(input instanceof Map<?, ?>)) return;
        for (Map.Entry<?, ?> item : ((Map<?, ?>) input).entrySet()) {
            if (item.getKey() instanceof String && item.getValue() instanceof String)
                target.put((String) item.getKey(), (String) item.getValue());
        }
    }
}
