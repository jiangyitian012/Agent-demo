package com.aic4j;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.checkpoint.MemorySaver;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.AgentStateFactory;
import org.bsc.langgraph4j.state.StateSnapshot;
import org.junit.jupiter.api.Test;

/** 验证真正的节点暂停与恢复，不依赖数据库和外部模型。 */
class GraphBreakpointTest {
    private static class Factory implements AgentStateFactory<AgentState> {
        public AgentState apply(Map<String, Object> state) {
            return new AgentState(state);
        }
    }

    private static class Step implements NodeAction<AgentState> {
        private final String name;

        Step(String name) {
            this.name = name;
        }

        public Map<String, Object> apply(AgentState state) {
            return Map.of(name, "已执行");
        }
    }

    @Test
    void interruptsBeforeFirstAndAfterEachNode() throws Exception {
        StateGraph<AgentState> builder = new StateGraph<AgentState>(new Factory());
        builder.addNode("nlu", node_async(new Step("nlu")));
        builder.addNode("dst", node_async(new Step("dst")));
        builder.addNode("nlg", node_async(new Step("nlg")));
        builder.addEdge(START, "nlu");
        builder.addEdge("nlu", "dst");
        builder.addEdge("dst", "nlg");
        builder.addEdge("nlg", END);
        CompiledGraph<AgentState> graph =
                builder.compile(
                        CompileConfig.builder()
                                .checkpointSaver(new MemorySaver())
                                .releaseThread(false)
                                .interruptBefore("nlu")
                                .interruptAfter("nlu", "dst")
                                .build());
        RunnableConfig config = RunnableConfig.builder().threadId("breakpoint-test").build();
        graph.invoke(Map.of("message", "测试"), config);
        StateSnapshot<AgentState> initial = graph.getState(config);
        assertEquals("nlu", initial.next());
        assertFalse(initial.state().data().containsKey("nlu"));
        graph.invoke(GraphInput.resume(), config);
        StateSnapshot<AgentState> afterNlu = graph.getState(config);
        assertEquals("dst", afterNlu.next());
        assertEquals("已执行", afterNlu.state().data().get("nlu"));
        assertFalse(afterNlu.state().data().containsKey("dst"));
        graph.invoke(GraphInput.resume(), config);
        StateSnapshot<AgentState> afterDst = graph.getState(config);
        assertEquals("nlg", afterDst.next());
        assertEquals("已执行", afterDst.state().data().get("dst"));
        assertFalse(afterDst.state().data().containsKey("nlg"));
        graph.invoke(GraphInput.resume(), config);
        StateSnapshot<AgentState> afterNlg = graph.getState(config);
        assertEquals(END, afterNlg.next());
        assertEquals("已执行", afterNlg.state().data().get("nlg"));
    }
}
