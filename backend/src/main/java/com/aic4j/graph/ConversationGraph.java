package com.aic4j.graph;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import com.aic4j.service.SkillRuntimeService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.EdgeAction;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.AgentStateFactory;
import org.springframework.stereotype.Component;

/**
 * 三种入口共用同一张图定义。普通对话只在等待授权时停下，调试图在每个节点边界停下。
 * 观察节点唯一的回边指向只读检索，不能借补查重放 DST、技能创建或已执行的外部动作。
 */
@Component
public class ConversationGraph {
    private final Map<String, NodeAction<AgentState>> actions = new LinkedHashMap<>();
    private final SkillRuntimeService skills;

    /** 注册全部节点。工具实际执行只允许从 await 后的受保护断点恢复。 */
    public ConversationGraph(NluNode nlu, DstNode dst, DplNode dpl, SkillNode skill,
            ContextNode context, ObservationNode observe, ToolNode tools, ContextBuilderNode build,
            NlgNode nlg, VerifierNode verify, CommitNode commit, SkillRuntimeService skills) {
        this.skills = skills;
        actions.put("nlu", nlu);
        actions.put("dst", dst);
        actions.put("dpl", dpl);
        actions.put("skill", skill);
        actions.put("context", context);
        actions.put("observe", observe);
        actions.put("tool", tools);
        actions.put("await", new WaitForApproval());
        actions.put("execute", new Execute(tools));
        actions.put("clarify", new Clarify());
        actions.put("build", build);
        actions.put("nlg", nlg);
        actions.put("verify", verify);
        actions.put("commit", commit);
    }

    /**
     * @param saver 当前入口专属的检查点保存器，生产使用 Redisson RedisSaver
     * @param debug 为真时首节点前和每个非终止节点后中断
     * @return 共享同一分支约束的编译图
     * @throws Exception 节点或边的声明不完整时在启动阶段失败
     */
    public CompiledGraph<AgentState> compile(BaseCheckpointSaver saver, boolean debug) throws Exception {
        StateGraph<AgentState> graph = new StateGraph<>(new Factory());
        for (Map.Entry<String, NodeAction<AgentState>> entry : actions.entrySet())
            graph.addNode(entry.getKey(), node_async(new DebugNode(entry.getKey(), entry.getValue(), debug, skills)));
        graph.addEdge(START, "nlu");
        graph.addEdge("nlu", "dst");
        graph.addEdge("dst", "dpl");
        graph.addEdge("dpl", "skill");
        branch(graph, "skill", "context", "tool", "build");
        graph.addEdge("context", "observe");
        branch(graph, "observe", "context", "clarify", "tool", "build");
        branch(graph, "tool", "await", "clarify", "build");
        graph.addEdge("await", "execute");
        branch(graph, "execute", "await", "clarify", "build");
        graph.addEdge("clarify", "commit");
        branch(graph, "build", "clarify", "nlg");
        branch(graph, "nlg", "verify", "commit");
        graph.addEdge("verify", "commit");
        graph.addEdge("commit", END);
        var config = CompileConfig.builder().checkpointSaver(saver).releaseThread(false);
        if (debug) {
            String[] stops = actions.keySet().toArray(new String[0]);
            config.interruptBefore("nlu").interruptAfter(java.util.Arrays.copyOf(stops, stops.length - 1));
        } else config.interruptAfter("await");
        return graph.compile(config.build());
    }

    /** 只允许跳转到声明过的节点，模型返回的任意字符串不得直接控制图的执行位置。 */
    private void branch(StateGraph<AgentState> graph, String source, String... targets) throws Exception {
        Map<String, String> edges = new LinkedHashMap<>();
        for (String target : targets) edges.put(target, target);
        graph.addConditionalEdges(source, edge_async(new Route(source)), edges);
    }

    /** 每个检查点恢复为新的状态视图。 */
    private static class Factory implements AgentStateFactory<AgentState> {
        @Override public AgentState apply(Map<String, Object> fields) { return new AgentState(fields); }
    }

    /** 本地路由依据已经校验的状态，避免为分支选择再次调用模型。 */
    private record Route(String source) implements EdgeAction<AgentState> {
        @Override public String apply(AgentState state) {
            Map<String, Object> data = state.data();
            // 召回命中后还要经过预算裁剪。必选材料放不下时不能以空证据继续生成。
            if ("build".equals(source)) return state.<String>value("clarification").orElse("").isBlank() ? "nlg" : "clarify";
            if ("nlg".equals(source)) return Boolean.TRUE.equals(data.get("reviewRequired")) ? "verify" : "commit";
            if ("tool".equals(source) || "execute".equals(source)) {
                if (Boolean.TRUE.equals(data.get("toolPending"))) return "await";
                if (data.get("tool") instanceof Map<?, ?> tool
                        && List.of("UNKNOWN", "RUNNING", "CANCELLED", "EXPIRED").contains(String.valueOf(tool.get("status"))))
                    return "clarify";
                return "build";
            }
            if ("skill".equals(source) && "CONTEXT".equals(data.get("route"))) return "context";
            if ("observe".equals(source)) {
                if ("CLARIFY".equals(data.get("observeRoute"))) return "clarify";
                if ("RETRY".equals(data.get("observeRoute"))) return "context";
            }
            if (((Number) data.getOrDefault("skillRunId", 0L)).longValue() > 0) return "tool";
            if (data.get("dpl") instanceof Map<?, ?> plan && plan.get("toolIds") instanceof List<?> ids && !ids.isEmpty())
                return "tool";
            return "build";
        }
    }

    /** 将待确认动作变成明确的中断点，等待期间不占用会话锁。 */
    private static class WaitForApproval implements NodeAction<AgentState> {
        @Override public Map<String, Object> apply(AgentState state) {
            if (Boolean.TRUE.equals(state.data().get("debugMode"))) throw new IllegalStateException("调试不允许提交真实操作");
            return Map.of("approval", "WAITING");
        }
    }

    /** 只有服务层核对原始执行主体、检查点和一次性凭证后才能将决策写入恢复输入。 */
    private record Execute(ToolNode tools) implements NodeAction<AgentState> {
        @Override public Map<String, Object> apply(AgentState state) {
            if ("APPROVED".equals(state.data().get("approval"))) return tools.execute(state);
            if (!"CANCELLED".equals(state.data().get("approval")) && !"EXPIRED".equals(state.data().get("approval")))
                throw new SecurityException("缺少当前动作的确认");
            tools.cancel(state);
            return Map.of("toolPending", false, "toolConfirmation", Map.of(), "toolSession", "",
                    "tool", Map.of("status", state.data().get("approval")));
        }
    }

    /** 澄清、取消和不确定结果由程序明确告知，避免让模型臆测执行成功。 */
    private static class Clarify implements NodeAction<AgentState> {
        @Override public Map<String, Object> apply(AgentState state) {
            String text = state.<String>value("clarification").orElse("");
            if (state.data().get("tool") instanceof Map<?, ?> action) {
                String status = String.valueOf(action.get("status"));
                if ("CANCELLED".equals(status)) text = "已取消本次待确认的操作。";
                if ("EXPIRED".equals(status)) text = "本次操作的确认已过期，请重新发起。";
                if ("UNKNOWN".equals(status) || "RUNNING".equals(status)) text = "外部操作的结果尚未确认，请核对后再操作。系统不会自动重发。";
            }
            return Map.of("clarification", text.isBlank() ? "目前资料不足，请补充要查询的具体对象。" : text);
        }
    }
}
