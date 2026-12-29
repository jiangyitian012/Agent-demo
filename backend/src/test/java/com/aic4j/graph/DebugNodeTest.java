package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.Test;

/** 验证节点轨迹记录真实更新及前后值。 */
class DebugNodeTest {
    /**
     * LangGraph4j 图节点，负责Example阶段处理。
     */
    private static class ExampleNode implements NodeAction<AgentState> {
        int calls;

        /**
         * 执行当前操作并返回处理结果。
         * @param state 当前图共享状态。
         * @return 返回本次操作生成的结果字段映射。
         */
        public Map<String, Object> apply(AgentState state) {
            calls++;
            return Map.of("turn", 2, "slots", Map.of("语言", "中文"));
        }
    }

    /**
     * 验证调试包装器只执行一次真实节点，并记录输出前后的状态变化。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void wrapsOnceAndRecordsStateChanges() throws Exception {
        ExampleNode real = new ExampleNode();
        DebugNode debug = new DebugNode("dst", real);
        AgentState original =
                new AgentState(Map.of("turn", 1, "slots", Map.of(), "message", "语言=中文"));
        Map<String, Object> updated = debug.apply(original);
        assertEquals(1, real.calls);
        assertEquals(1, original.data().get("turn"));
        assertEquals(2, updated.get("turn"));
        List<?> trace = (List<?>) updated.get("debugTrace");
        Map<?, ?> step = (Map<?, ?>) trace.get(0);
        Map<?, ?> changes = (Map<?, ?>) step.get("changes");
        Map<?, ?> turn = (Map<?, ?>) changes.get("turn");
        assertEquals("dst", step.get("node"));
        assertEquals(1, turn.get("before"));
        assertEquals(2, turn.get("after"));
    }
}
