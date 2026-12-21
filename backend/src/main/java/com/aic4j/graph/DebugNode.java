package com.aic4j.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;

/** 仅在调试图包装真实节点，记录节点实际输入、输出和状态变化。 */
public class DebugNode implements NodeAction<AgentState> {
    private final String name;
    private final NodeAction<AgentState> delegate;

    public DebugNode(String name, NodeAction<AgentState> delegate) {
        this.name = name;
        this.delegate = delegate;
    }

    /** 执行真实节点并记录其输入、输出、字段变化和耗时，供可视化断点查看。 */
    public Map<String, Object> apply(AgentState state) throws Exception {
        Map<String, Object> input = selectedInput(state.data());
        long start = System.nanoTime();
        Map<String, Object> output = new LinkedHashMap<String, Object>(delegate.apply(state));
        long elapsed = (System.nanoTime() - start) / 1000000;
        Map<String, Object> changes = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : output.entrySet()) {
            Object before = state.data().get(entry.getKey());
            if (!Objects.deepEquals(before, entry.getValue())) {
                Map<String, Object> change = new LinkedHashMap<String, Object>();
                change.put("before", before);
                change.put("after", entry.getValue());
                changes.put(entry.getKey(), change);
            }
        }
        Map<String, Object> step = new LinkedHashMap<String, Object>();
        step.put("node", name);
        step.put("durationMs", elapsed);
        step.put("input", input);
        step.put("output", output);
        step.put("changes", changes);
        List<Object> trace = new ArrayList<Object>();
        Object existing = state.data().get("debugTrace");
        if (existing instanceof List<?>) trace.addAll((List<?>) existing);
        trace.add(step);
        Map<String, Object> updates = new LinkedHashMap<String, Object>(output);
        updates.put("debugTrace", trace);
        return updates;
    }

    private Map<String, Object> selectedInput(Map<String, Object> state) {
        List<String> keys;
        if ("nlu".equals(name)) keys = List.of("message", "provider", "model", "history", "historyTurns", "historyArchive");
        else if ("dst".equals(name)) keys = List.of("message", "nlu", "history", "historyArchive", "slots", "turn");
        else if ("dpl".equals(name))
            keys = List.of("knowledgeId", "memoryLibraryId", "hasMemoryMounts", "nlu", "dst");
        else if ("skill".equals(name))
            keys = List.of("agentId", "message", "requestedSkillCode", "dpl", "knowledgeId", "hasMemoryMounts");
        else if ("context".equals(name))
            keys = List.of("message", "nlu", "knowledgeId", "agentId", "userKey", "memoryEntities");
        else
            keys =
                    List.of(
                            "systemPrompt",
                            "provider",
                            "model",
                            "history", "historyArchive",
                            "slots",
                            "evidence",
                            "memories", "retrieval");
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (String key : keys) if (state.containsKey(key)) result.put(key, state.get(key));
        return result;
    }
}
