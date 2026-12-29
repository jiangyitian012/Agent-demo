package com.aic4j.graph;

import com.aic4j.model.ModelCallContext;
import com.aic4j.service.SkillRuntimeService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;

/**
 * 图调试包装节点：调用实际的图节点，并记录输入快照、输出增量、状态变化与耗时。
 * 该包装器只选择调试所需字段，不替代被包装节点的处理逻辑。
 */
public class DebugNode implements NodeAction<AgentState> {
    private final boolean detailed;
    private final SkillRuntimeService skills;
    private final String name;
    private final NodeAction<AgentState> delegate;

    /**
     * 包装一个实际图节点，指定调试记录中使用的节点名称。
     *
     * @param name 节点名称，用来选择需要记录的输入字段
     * @param delegate 被包装并实际执行业务处理的节点
     */
    public DebugNode(String name, NodeAction<AgentState> delegate) {
        this(name, delegate, true, null);
    }

    /**
     * @param name 稳定节点名称
     * @param delegate 实际节点，在当前授权上下文中执行
     * @param detailed 仅单步调试保留字段差异，普通请求只记录性能与分支
     * @param skills 发生错误时关闭已建立的技能运行记录
     */
    public DebugNode(String name, NodeAction<AgentState> delegate, boolean detailed, SkillRuntimeService skills) {
        this.detailed = detailed;
        this.skills = skills;
        this.name = name;
        this.delegate = delegate;
    }

    /**
     * 执行真实节点并记录输入、输出、发生变化的字段以及毫秒级耗时。
     * 执行成功后将本次记录追加到已有 debugTrace，再与节点输出一起写回图状态。
     *
     * @param state 本轮真实节点收到的图共享状态
     * @return 真实节点的输出增量，以及追加本次记录后的 debugTrace
     * @throws Exception 被包装节点执行失败时原样向上抛出
     */
    public Map<String, Object> apply(AgentState state) throws Exception {
        // 执行前先截取相关输入，耗时仅计算被包装节点的执行时间。
        Map<String, Object> input = detailed ? selectedInput(state.data()) : Map.of();
        long[] beforeUsage = totals();
        ModelCallContext.beginNode();
        long start = System.nanoTime();
        Map<String, Object> updates;
        try {
            // 只公开粗粒度进度，外部调用方不能从事件中读取节点参数或路由详情。
            if ("context".equals(name)) ModelCallContext.progress("retrieving");
            if ("nlg".equals(name)) ModelCallContext.progress("generating");
            if ("verify".equals(name)) ModelCallContext.progress("verifying");
            updates = new LinkedHashMap<>(delegate.apply(state));
        } catch (Exception error) {
            if (skills != null && state.data().get("skillRunId") instanceof Number run && run.longValue() > 0) {
                try { skills.finish(run.longValue(), false, "节点执行失败：" + name); }
                catch (RuntimeException ignored) { error.addSuppressed(ignored); }
            }
            throw error;
        }
        Map<String, Object> output = new LinkedHashMap<>();
        // 工具密文、一次性凭证和组装后的整段提示禁止进入可导出的差异快照。
        if (detailed) for (Map.Entry<String, Object> field : updates.entrySet()) {
            if (!List.of("prepared", "toolSession", "toolConfirmation").contains(field.getKey()))
                output.put(field.getKey(), field.getValue());
        }
        long elapsed = (System.nanoTime() - start) / 1000000;
        Map<String, Object> changes = new LinkedHashMap<String, Object>();
        // 对节点返回的每个字段比较更新前后值，只记录真正发生变化的字段。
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
        long[] afterUsage = totals();
        List<String> ids = ModelCallContext.nodeRequests();
        step.put("modelCalls", ids.size());
        step.put("modelRequestIds", ids);
        String requestId = ids.isEmpty() ? "" : ids.get(ids.size() - 1);
        // DPL 只核验共享的规划，并不重复计费。
        if ("nlu".equals(name)) updates.put("plannerRequestId", requestId);
        if ("dpl".equals(name)) requestId = state.<String>value("plannerRequestId").orElse("");
        step.put("requestId", requestId);
        step.put("usage", Map.of("input_tokens", afterUsage[0] - beforeUsage[0],
                "output_tokens", afterUsage[1] - beforeUsage[1]));
        if (detailed) {
        step.put("input", input);
        step.put("output", output);
        step.put("changes", changes);
        }
        // 沿用已有调试轨迹并追加本步骤，不覆盖前面节点的执行记录。
        List<Object> trace = new ArrayList<Object>();
        String traceKey = detailed ? "debugTrace" : "trace";
        Object existing = state.data().get(traceKey);
        if (existing instanceof List<?>) trace.addAll((List<?>) existing);
        trace.add(step);
        updates.put(traceKey, trace);
        return updates;
    }

    /** 对厂商返回的实际 Token 计数取差值，避免把整轮累计量重复计入各节点。 */
    private long[] totals() {
        long[] values = new long[2];
        if (ModelCallContext.currentUsage().get("models") instanceof List<?> rows)
            for (Object item : rows) if (item instanceof Map<?, ?> row) {
                if (row.get("input_tokens") instanceof Number n) values[0] += n.longValue();
                if (row.get("output_tokens") instanceof Number n) values[1] += n.longValue();
            }
        return values;
    }

    /**
     * 按节点名称选择需要记录的状态字段；状态中不存在的字段不放入快照。
     * NLU、DST、DPL、技能、上下文节点使用各自的字段集合，其余节点使用生成阶段字段。
     *
     * @param state 节点执行前的完整状态字段映射
     * @return 与当前节点相关的输入字段快照
     */
    private Map<String, Object> selectedInput(Map<String, Object> state) {
        List<String> keys;
        if ("nlu".equals(name)) keys = List.of("message", "provider", "model", "history", "historyTurns", "historyArchive");
        else if ("dst".equals(name)) keys = List.of("message", "nlu", "history", "historyArchive", "slots", "turn");
        else if ("dpl".equals(name))
            keys = List.of("message", "agentName", "agentDescription", "history", "historyTurns",
                    "knowledgeId", "memoryLibraryId", "hasMemoryMounts", "nlu", "dst");
        else if ("skill".equals(name))
            keys = List.of("agentId", "message", "requestedSkillCode", "dpl", "knowledgeId", "hasMemoryMounts");
        else if ("observe".equals(name)) keys = List.of("dpl", "retrieval", "evidence", "memories");
        else if ("tool".equals(name)) keys = List.of("dpl", "skill", "observation");
        else if ("commit".equals(name)) keys = List.of("draft", "clarification", "verify", "checkedText");
        else if ("verify".equals(name)) keys = List.of("draft", "reviewMode", "evidence", "memories", "toolResults");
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
