package com.aic4j.service.impl.tool;

import com.aic4j.service.impl.outbound.OutboundLimits;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.AgentPlugin;
import com.aic4j.entity.ToolOperation;
import com.aic4j.graph.ToolNode;
import com.aic4j.mapper.AgentPluginMapper;
import com.aic4j.mapper.ToolOperationMapper;
import com.aic4j.model.ModelCallContext;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ModelService;
import com.aic4j.service.SkillRuntimeService;
import com.aic4j.service.SkillSandboxService;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

/**
 * 覆盖工具节点暂停、恢复、过期和重复执行的安全边界。
 * 模型、网络、数据库与脚本均用替身，检查点的游标使用独立临时密钥真实加解密。
 */
class ToolCheckpointTest {
    private final AgentPluginMapper plugins = mock(AgentPluginMapper.class);
    private final ModelService models = mock(ModelService.class);
    private final SkillRuntimeService skills = mock(SkillRuntimeService.class);
    private final SkillSandboxService sandbox = mock(SkillSandboxService.class);
    private final SafeRemoteClient remote = mock(SafeRemoteClient.class);
    private final ToolOperationLedger ledger = mock(ToolOperationLedger.class);
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Object> state = new LinkedHashMap<>();
    private final AgentPlugin plugin = new AgentPlugin();
    private SecretCipher cipher;
    private ToolNode node;

    /**
     * 为一次独立的第三方对话挂载测试工具。只按工具定义生成候选，强制确认标志也不能跳过待办。
     *
     * @param directory 测试框架生成的独立目录，不读取应用的主密钥
     * @throws Exception 临时密钥创建失败时中止本例
     */
    @BeforeEach void setup(@TempDir Path directory) throws Exception {
        TenantContext.set(12L);
        cipher = new SecretCipher(directory.resolve("tool.key").toString());
        ToolDirectory directoryPolicy = mock(ToolDirectory.class);
        when(directoryPolicy.scope(anyLong(), anyLong())).thenReturn(new ToolDirectory.Scope(false, java.util.Set.of(14L)));
        when(directoryPolicy.resolve(plugin)).thenReturn(plugin);
        when(directoryPolicy.status(any())).thenReturn(new ToolDirectory.Status(true, null, "", "可用"));
        node = new ToolNode(new ToolExecutionServiceImpl(plugins, models, skills, sandbox, ledger, json, cipher, remote,
                directoryPolicy, new OutboundLimits(4, 2)));
        plugin.id = 14L;
        plugin.agentId = 7L;
        plugin.enabled = true;
        plugin.protocol = "HTTP_JSON";
        plugin.endpointUrl = "https://example.com/tool";
        plugin.toolId = "notes";
        plugin.name = "笔记";
        plugin.description = "保存一段文字";
        plugin.schemaJson = "{\"type\":\"object\",\"required\":[\"title\"],\"properties\":{\"title\":{\"type\":\"string\"}}}";
        when(plugins.selectList(any())).thenReturn(List.of(plugin));
        when(plugins.selectById(14L)).thenReturn(plugin);
        state.put("provider", "DEEPSEEK");
        state.put("model", "test");
        state.put("message", "保存刚才的讲解");
        state.put("agentId", 7L);
        state.put("threadId", "thread-1");
        state.put("turnId", "turn-1");
        state.put("userKey", "subject-1");
        state.put("skillAccessKeyId", 17L);
        state.put("skillToolsConfirmed", true);
        state.put("dpl", Map.of("toolIds", List.of("notes")));
        when(ledger.prepare(anyLong(), anyString(), anyString(), anyString(), anyString())).thenAnswer(
                new Answer<ToolOperation>() {
                    /** 生成与传入动作 ID 一致的独立待办。 */
                    @Override public ToolOperation answer(InvocationOnMock invocation) {
                        ToolOperation row = new ToolOperation();
                        row.operationId = invocation.getArgument(2);
                        row.status = "WAITING";
                        row.expiresAt = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10);
                        return row;
                    }
                });
    }

    /** 清理当前线程的模拟租户，防止影响同一 JVM 中的其他测试。 */
    @AfterEach void clear() { TenantContext.clear(); }

    /**
     * @param id 由工具模型生成的调用 ID
     * @param title 此动作将要写入的笔记标题
     * @return 兼容工具模型的调用对象
     */
    private Map<String, Object> call(String id, String title) {
        return Map.of("id", id, "function", Map.of("name", "plugin_14", "arguments",
                json.valueToTree(Map.of("title", title)).toString()));
    }

    /** 从模型返回一次写操作并停到真实执行之前，供异常与授权场景复用。 */
    private void pause() {
        when(models.toolStep(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(Map.of("tool_calls", List.of(call("first", "提纲"))), Map.of("content", "结束"));
        state.putAll(node.apply(new AgentState(state)));
        assertEquals(true, state.get("toolPending"));
        verifyNoInteractions(remote);
    }

    /**
     * 一次模型响应有两项写操作时，每个检查点只释放其中一项。
     * 同时验证第三方固定参数覆盖模型同名值，脱敏展示不破坏真正传出的参数。
     *
     * @throws Exception 测试输入的 JSON 构造失败
     */
    @Test void resumeOneActionAtATimeWithoutResettingBudget() throws Exception {
        when(models.toolStep(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(Map.of("tool_calls", List.of(call("first", "甲"), call("second", "乙"))), Map.of("content", "结束"));
        when(remote.postPlugin(anyString(), anyString(), anyString(), isNull(), isNull(), isNull(), anyString()))
                .thenReturn(new SafeRemoteClient.PluginResponse("写入成功", null));
        try (ModelCallContext context = ModelCallContext.open(null, null, null, false)) {
            context.setPluginParameters(Map.of("notes", json.readTree("{\"apiKey\":\"test-value\"}")));
            state.putAll(node.apply(new AgentState(state)));
        }
        Map<?, ?> first = (Map<?, ?>) state.get("toolConfirmation");
        assertFalse(first.toString().contains("test-value"));
        assertFalse(state.get("toolSession").toString().contains("test-value"));
        verifyNoInteractions(remote);
        state.putAll(node.execute(new AgentState(state)));
        Map<?, ?> second = (Map<?, ?>) state.get("toolConfirmation");
        assertNotEquals(first.get("operationId"), second.get("operationId"));
        assertNotEquals(first.get("token"), second.get("token"));
        verify(remote).postPlugin(anyString(), contains("test-value"), anyString(), isNull(), isNull(), isNull(),
                eq(first.get("operationId").toString()));
        state.putAll(node.execute(new AgentState(state)));
        assertEquals(false, state.get("toolPending"));
        assertEquals("", state.get("toolSession"));
        assertEquals(Map.of("status", "SUCCESS", "modelRounds", 2, "callCount", 2), state.get("tool"));
        verify(remote, times(2)).postPlugin(anyString(), anyString(), anyString(), isNull(), isNull(), isNull(), anyString());
    }

    /** 验证操作恢复必须绑定发起时的租户、接入凭据、会话、实体、轮次和目标。 */
    @Test void changedIdentityOrEndpointCannotConsumeApproval() {
        pause();
        for (String key : List.of("userKey", "threadId", "turnId", "skillAccessKeyId")) {
            Object saved = state.put(key, "other");
            assertRejected();
            state.put(key, saved);
        }
        TenantContext.set(13L);
        assertRejected();
        TenantContext.set(12L);
        plugin.endpointUrl = "https://example.com/another";
        assertRejected();
        verify(ledger, never()).claim(anyString(), anyString(), anyString());
        verifyNoInteractions(remote);
    }

    /** 在当前变更后的状态中恢复，必须在发起请求前被拒绝。 */
    private void assertRejected() {
        assertThrows(SecurityException.class, new Executable() {
            /** 使用变更后的真实图状态发起恢复。 */
            @Override public void execute() { node.execute(new AgentState(state)); }
        });
    }

    /** 写操作已成功但图后续阶段失败时，应复用动作账本中的结果。 */
    @Test void successfulReplayDoesNotResend() {
        pause();
        ToolOperation saved = new ToolOperation();
        saved.status = "SUCCESS";
        when(ledger.claim(anyString(), anyString(), anyString())).thenReturn(saved);
        when(ledger.completed(saved)).thenReturn("已经保存");
        assertTrue(node.execute(new AgentState(state)).get("toolResults").toString().contains("已经保存"));
        verifyNoInteractions(remote);
    }

    /** 网络超时不代表下游写入失败，未核对前不得自动重发。 */
    @Test void ambiguousRemoteFailureIsNotRetried() {
        pause();
        when(remote.postPlugin(anyString(), anyString(), anyString(), isNull(), isNull(), isNull(), anyString()))
                .thenThrow(new IllegalStateException("响应超时"));
        Map<String, Object> result = node.execute(new AgentState(state));
        assertEquals("UNKNOWN", ((Map<?, ?>) result.get("tool")).get("status"));
        verify(ledger).finish(anyString(), anyString(), anyString(), isNull());
        verify(remote).postPlugin(anyString(), anyString(), anyString(), isNull(), isNull(), isNull(), anyString());
    }

    /** 取消仅消费该动作的授权，不会触发执行权领取。 */
    @Test void cancelDoesNotExecute() {
        pause();
        node.cancel(new AgentState(state));
        verify(ledger).cancel(anyString(), anyString(), anyString());
        verify(ledger, never()).claim(anyString(), anyString(), anyString());
        verifyNoInteractions(remote);
    }

    /** 仅有说明的技能跳过脚本、资源和工具模型。 */
    @Test void markdownOnlySkillSkipsInference() {
        state.put("dpl", Map.of("toolIds", List.of()));
        state.put("skillRunId", 88L);
        assertEquals("NOT_REQUIRED", ((Map<?, ?>) node.apply(new AgentState(state)).get("tool")).get("status"));
        verifyNoInteractions(models, remote, ledger, sandbox);
    }

    /** 调试可以看到模拟工具回包，但不会创建真实待办、写外部数据或启动脚本。 */
    @Test void debugDoesNotCallTools() {
        state.put("debugMode", true);
        when(models.toolStep(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(Map.of("tool_calls", List.of(call("first", "调试标题"))), Map.of("content", "结束"));
        Map<String, Object> result = node.apply(new AgentState(state));
        assertEquals("SIMULATED", ((Map<?, ?>) result.get("tool")).get("status"));
        assertEquals(false, result.get("toolPending"));
        verifyNoInteractions(ledger, remote, sandbox);
    }

    /** 技能评测与调试采用相同的模拟策略，不能因旧版确认字段而调用真实外部工具。 */
    @Test void evaluationDoesNotRunExternalActions() {
        state.put("evaluationMode", true);
        when(models.toolStep(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(Map.of("tool_calls", List.of(call("first", "评测标题"))), Map.of("content", "结束"));
        Map<String, Object> result = node.apply(new AgentState(state));
        assertEquals("SIMULATED", ((Map<?, ?>) result.get("tool")).get("status"));
        assertEquals(false, result.get("toolPending"));
        verifyNoInteractions(ledger, remote, sandbox);
    }

    /** 验证真实账本仅在条件更新成功时允许执行，更新竞争失败后以数据库的新状态为准。 */
    @Test void lostClaimReadsCommittedOutcome() {
        ToolOperationMapper mapper = mock(ToolOperationMapper.class);
        ToolOperationLedger real = new ToolOperationLedger(mapper, cipher);
        when(mapper.insert(any(ToolOperation.class))).thenReturn(1);
        ToolOperation waiting = real.prepare(7, "scope", "op", "notes", "nonce");
        ToolOperation done = new ToolOperation();
        done.status = "SUCCESS";
        done.operationId = waiting.operationId;
        done.scopeHash = waiting.scopeHash;
        done.tokenHash = waiting.tokenHash;
        done.resultCipher = cipher.encrypt("op已提交");
        when(mapper.selectById("op")).thenReturn(waiting, done);
        when(mapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(0);
        assertEquals("已提交", real.completed(real.claim("scope", "op", "nonce")));
        assertThrows(SecurityException.class, new Executable() {
            /** 正确作用域也不能使用另一项操作的令牌。 */
            @Override public void execute() { real.claim("scope", "op", "other"); }
        });
    }
}
