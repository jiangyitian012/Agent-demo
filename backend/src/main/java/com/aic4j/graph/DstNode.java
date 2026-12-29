package com.aic4j.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 对话状态跟踪节点：整理图状态中恢复的会话消息，并合并 NLU 本轮识别的槽位。
 * 短期历史和槽位随图检查点保存；长期记忆由独立的记忆库处理。
 */
@Component
public class DstNode implements NodeAction<AgentState> {
    /**
     * 恢复最近消息与槽位，按照短期记忆轮数裁剪旧数据，再加入本轮用户输入。
     * 启用历史摘录时，移出短期历史的旧消息会以原文首尾片段的形式保留，最多保留 10 条。
     *
     * @param state 包含 history、historyTurns、历史摘录开关和 nlu 实体的图状态
     * @return 包含更新后消息、摘录、轮数、槽位及调试摘要的状态增量
     */
    public Map<String, Object> apply(AgentState state) {
        // 同一个 turnId 的检查点重入只复用已经提交的槽位和轮次，同文的新问题仍是独立一轮。
        String turnId = state.<String>value("turnId").orElse("");
        if (!turnId.isBlank() && turnId.equals(state.data().get("dstTurnId"))
                && state.data().get("dst") instanceof Map<?, ?> savedTurn) {
            return Map.of("dst", savedTurn);
        }
        List<Map<String, String>> history = new ArrayList<Map<String, String>>();
        // 检查点数据按 Map 读取；忽略不是消息对象的历史项，避免强制转换失败。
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
        // 将配置限制在 0～30 轮；轮数为 0 时不保留旧消息，也不启用历史摘录。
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
        // 每轮按一问一答两条消息计数；超出部分先摘录，再从短期历史中移除。
        while (history.size() > turns * 2) {
            Map<String, String> old = history.remove(0);
            if (archiveEnabled) archive.add(Map.of("role", old.get("role"), "content", excerpt(old.get("content"))));
        }
        while (archive.size() > 10) archive.remove(0);
        // 在裁剪旧消息之后加入本轮输入，使 NLG 能读取当前问题。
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
        // 保留最近各轮槽位，按旧到新的顺序合并；本轮同名实体覆盖旧值。
        while (slotTurns.size() > turns) slotTurns.remove(0);
        for (Map<String, String> previous : slotTurns) slots.putAll(previous);
        Object understanding = state.data().get("nlu");
        Map<String, String> currentSlots = new LinkedHashMap<String, String>();
        if (understanding instanceof Map<?, ?>)
            copyStrings(((Map<?, ?>) understanding).get("entities"), currentSlots);
        slots.putAll(currentSlots);
        slotTurns.add(currentSlots);
        // 轮数在此节点递增一次；返回值由 LangGraph4j 合并回共享状态。
        int turn = state.<Integer>value("turn").orElse(0);
        return Map.of(
                "dstTurnId",
                turnId,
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

    /**
     * 从动态对象中复制字符串类型的槽位键和值，过滤掉非 Map 或非字符串项。
     *
     * @param input 检查点或 NLU 输出中的原始槽位对象
     * @param target 接收有效槽位的目标映射；相同键会被新值覆盖
     */
    private void copyStrings(Object input, Map<String, String> target) {
        if (!(input instanceof Map<?, ?>)) return;
        for (Map.Entry<?, ?> item : ((Map<?, ?>) input).entrySet()) {
            if (item.getKey() instanceof String && item.getValue() instanceof String)
                target.put((String) item.getKey(), (String) item.getValue());
        }
    }

    /**
     * 生成历史消息摘录：超过 300 个字符时保留约 200 字开头和 99 字结尾。
     * 截断位置避开代理对；只使用原文，不让模型补充事实。
     *
     * @param text 待归档的历史消息内容
     * @return 原文或首尾之间以省略号连接的摘录
     */
    private String excerpt(String text) {
        if (text.length() <= 300) return text;
        int head = Character.isHighSurrogate(text.charAt(199)) ? 199 : 200;
        int tail = text.length() - 99;
        if (Character.isLowSurrogate(text.charAt(tail))) tail--;
        return text.substring(0, head) + "…" + text.substring(tail);
    }
}
