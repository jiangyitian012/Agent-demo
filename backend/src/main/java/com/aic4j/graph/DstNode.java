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
        boolean archiveEnabled = turns > 0 && Boolean.TRUE.equals(state.data().get("historyArchiveEnabled"));
        List<Map<String, String>> archive = new ArrayList<Map<String, String>>();
        Object previousArchive = state.data().get("historyArchive");
        if (archiveEnabled && previousArchive instanceof List<?>) {
            for (Object entry : (List<?>) previousArchive) {
                if (entry instanceof Map<?, ?>) {
                    Map<?, ?> item = (Map<?, ?>) entry;
                    if (item.get("role") instanceof String && item.get("content") instanceof String)
                        archive.add(Map.of("role", (String) item.get("role"), "content", (String) item.get("content")));
                }
            }
        }
        while (history.size() > turns * 2) {
            Map<String, String> old = history.remove(0);
            if (archiveEnabled) archive.add(Map.of("role", old.get("role"), "content", excerpt(old.get("content"))));
        }
        while (archive.size() > 10) archive.remove(0);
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
                "historyArchive",
                archive,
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
                        "archiveCount",
                        archive.size(),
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

    /** 摘录只保留原文片段，不让模型自行补充事实。 */
    private String excerpt(String text) {
        if (text.length() <= 300) return text;
        int head = Character.isHighSurrogate(text.charAt(199)) ? 199 : 200;
        int tail = text.length() - 99;
        if (Character.isLowSurrogate(text.charAt(tail))) tail--;
        return text.substring(0, head) + "…" + text.substring(tail);
    }
}
