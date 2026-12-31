package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Agent;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.TenantContext;
import com.aic4j.service.GraphService;
import com.aic4j.service.GraphTurn;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.ModelService;
import com.aic4j.service.ToolExecutionService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;

/**
 * 用真实的 LangGraph4j 条件边、RedisSaver 和 GraphServiceImpl 验证工具中断与恢复。
 * 只替换模型、规划、执行器和定时调度。随机会话独占检查点，不连接实际插件或模型。
 */
@EnabledIfEnvironmentVariable(named = "AIC4J_IT_DB",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}(?:\\?.*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class ToolApprovalGraphIntegrationTest {
    @Autowired private GraphService graph;
    @Autowired private RedissonClient redis;
    @Autowired private KeyNamingStrategy keys;
    @Autowired private AgentMapper agents;
    @MockBean private ModelService models;
    @MockBean private SemanticRoutePlanner planner;
    @MockBean private ToolExecutionService tools;
    @MockBean private TaskScheduler scheduler;
    private final String session = UUID.randomUUID().toString();
    private final String user = "approval-" + UUID.randomUUID();
    private final String request = UUID.randomUUID().toString();
    private final Agent agent = new Agent();

    /** 构造一次无知识与记忆依赖的工具请求，真实授权入口应在 execute 之前返回。 */
    @BeforeEach void setup() {
        TenantContext.set(1L);
        agent.name = "断点恢复隔离测试";
        agent.provider = "DEEPSEEK";
        agent.model = "approval-fixture";
        agents.insert(agent);
        Map<String, Object> plan = Map.of("planningStatus", "MODEL_TOOL", "toolIds", List.of("notes"),
                "useKnowledge", false, "useMemory", false);
        when(planner.planCombined(any(), anyList(), anyMap())).thenReturn(new LinkedHashMap<>(plan));
        when(planner.authorize(any())).thenReturn(plan);
        when(tools.advance(anyMap(), eq(false))).thenReturn(waiting("first", Instant.now().plusSeconds(600)));
        when(tools.advance(anyMap(), eq(true))).thenReturn(completed());
        when(models.chatMessages(anyString(), anyString(), anyString(), anyList())).thenReturn("笔记已保存");
    }

    /** 仅清理当前用例随机创建的图线程，不对 Redis 数据库做整体清理。 */
    @AfterEach void release() {
        try {
            if (agent.id != null) {
                // 回执与检查点使用不同命名空间，只删除带有本例随机请求号的测试回执。
                for (Map<String, Object> snapshot : graph.history(agent.id, user, session)) {
                    if (snapshot.get("state") instanceof Map<?, ?> fields && request.equals(fields.get("requestId"))
                            && fields.get("turnId") instanceof String turn && turn.matches("[a-f0-9]{64}")) {
                        redis.getBucket("aic4j:v2:receipt:" + turn, StringCodec.INSTANCE).delete();
                        break;
                    }
                }
                graph.clearHistory(agent.id, user, session);
            }
        } finally {
            TenantContext.clear();
            ConsoleContext.clear();
        }
    }

    /**
     * @param subject 本次尝试恢复的内部主体
     * @param decision null 提交新问题，非空仅处理服务端保存的待办，不重新提交原文
     * @return 与控制器完成鉴权后相同的请求对象
     */
    private GraphTurn turn(String subject, GraphTurn.Decision decision) {
        return new GraphTurn(agent.id, subject, session, decision == null ? "把答案保存到笔记" : null,
                Map.of(), subject, Map.of(), Map.of(), null, false, 0L, null, null,
                Map.of(), request, decision, false);
    }

    /**
     * @param number 当前独立动作的令牌
     * @param expiry 控制本例是否模拟已过期的确认
     * @return 在执行器边界模拟的待确认动作
     */
    private Map<String, Object> waiting(String number, Instant expiry) {
        return Map.of("toolPending", true, "toolSession", "private-cursor", "toolResults", "",
                "tool", Map.of("status", "WAITING"), "toolConfirmation",
                Map.of("operationId", "note-" + number, "token", number, "expiresAt", expiry.toString(),
                        "toolId", "notes", "arguments", Map.of("title", "测试笔记")));
    }

    /** @return 模拟外部动作成功后的节点增量，不包含可再次执行的凭据 */
    private Map<String, Object> completed() {
        return Map.of("toolPending", false, "toolSession", "", "toolResults", "保存成功",
                "tool", Map.of("status", "SUCCESS"), "toolConfirmation", Map.of());
    }

    /**
     * @param response 由真实图服务返回的暂停信息
     * @param approve 是否同意执行
     * @return 绑定本次检查点的决定
     */
    private GraphTurn.Decision decision(Map<String, Object> response, boolean approve) {
        assertEquals("NEEDS_CONFIRMATION", response.get("status"));
        assertFalse(response.containsKey("toolSession"));
        Map<?, ?> action = (Map<?, ?>) response.get("confirmation");
        return new GraphTurn.Decision(action.get("checkpointId").toString(), action.get("token").toString(), approve);
    }

    /**
     * @param input 携带已使用、版本错误或不属于当前主体的确认
     */
    private void rejected(GraphTurn input) {
        assertThrows(MemoryConflictException.class, new Executable() {
            /** 必须在工具服务收到授权前被 GraphService 的身份或版本校验拒绝。 */
            @Override public void execute() { graph.run(input); }
        });
    }

    /** 恢复同一次暂停时换主体、换令牌、重复提交都不应触发另一项外部写入。 */
    @Test void resumeOnceAndReplayOriginalRequestWithoutCallingToolAgain() {
        Map<String, Object> pause = graph.run(turn(user, null));
        GraphTurn.Decision approval = decision(pause, true);
        // 既要覆盖工具确认的十分钟，也要保留会话代次直到 24 小时的幂等回执失效。
        Map<?, ?> state = (Map<?, ?>) graph.history(agent.id, user, session).get(0).get("state");
        RetainedRedisSaverTest.assertRetention(redis, keys, (String) state.get("threadId"), approval.checkpointId(), 10080);
        Map<String, Object> reread = graph.run(turn(user, new GraphTurn.Decision(null, null, null)));
        assertEquals(approval, decision(reread, true));
        assertEquals(approval, decision(graph.run(turn(user, null)), true));
        rejected(turn(user + "-other", approval));
        rejected(turn(user, new GraphTurn.Decision(approval.checkpointId(), "other", true)));
        rejected(turn(user, new GraphTurn.Decision("stale-checkpoint", approval.token(), true)));
        verify(tools, never()).advance(anyMap(), eq(true));
        verifyNoInteractions(models);
        Map<String, Object> answer = graph.run(turn(user, approval));
        assertEquals("COMPLETED", answer.get("status"));
        assertEquals("笔记已保存", answer.get("response"));
        assertEquals(1, ((Number) ((Map<?, ?>) answer.get("dst")).get("turn")).intValue());
        rejected(turn(user, approval));
        assertEquals(answer.get("turnId"), graph.run(turn(user, null)).get("turnId"));
        verify(tools).advance(anyMap(), eq(false));
        verify(tools).advance(anyMap(), eq(true));
        verify(models).chatMessages(anyString(), anyString(), anyString(), anyList());
    }

    /** 第二项写入需拥有另一个检查点与令牌。第一项的成功确认不可直接释放下一项。 */
    @Test void twoActionsRequireDistinctCheckpoints() {
        when(tools.advance(anyMap(), eq(true))).thenReturn(waiting("second", Instant.now().plusSeconds(600)), completed());
        GraphTurn.Decision first = decision(graph.run(turn(user, null)), true);
        GraphTurn.Decision second = decision(graph.run(turn(user, first)), true);
        assertNotEquals(first.checkpointId(), second.checkpointId());
        rejected(turn(user, first));
        assertEquals("笔记已保存", graph.run(turn(user, second)).get("response"));
        verify(tools, times(2)).advance(anyMap(), eq(true));
        verify(tools).advance(anyMap(), eq(false));
        verify(planner).planCombined(any(), anyList(), anyMap());
    }

    /** 取消从原检查点进入明确的结束分支，不生成成功回答，也不调度长期记忆。 */
    @Test void cancellationCannotBeReplayedAsConsent() {
        GraphTurn.Decision cancel = decision(graph.run(turn(user, null)), false);
        Map<String, Object> result = graph.run(turn(user, cancel));
        assertEquals("CANCELLED", ((Map<?, ?>) result.get("tool")).get("status"));
        assertEquals("NOT_QUEUED", ((Map<?, ?>) result.get("memoryWrite")).get("status"));
        rejected(turn(user, new GraphTurn.Decision(cancel.checkpointId(), cancel.token(), true)));
        verify(tools).cancel(anyMap());
        verify(tools, never()).advance(anyMap(), eq(true));
        verifyNoInteractions(models);
    }

    /** 即使提交了正确令牌，过期动作也只能进入取消路径。 */
    @Test void expiryCannotBeApproved() {
        when(tools.advance(anyMap(), eq(false))).thenReturn(waiting("expired", Instant.now().minusSeconds(1)));
        GraphTurn.Decision expired = decision(graph.run(turn(user, null)), true);
        Map<String, Object> result = graph.run(turn(user, expired));
        assertEquals("EXPIRED", ((Map<?, ?>) result.get("tool")).get("status"));
        verify(tools).cancel(anyMap());
        verify(tools, never()).advance(anyMap(), eq(true));
    }
}
