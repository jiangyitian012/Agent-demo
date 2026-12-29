package com.aic4j.graph;

import com.aic4j.model.ModelCallContext;
import com.aic4j.service.AttachmentService;
import com.aic4j.service.ModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 回答交付边界。覆盖裁剪之后证据丢失、流式草稿泄露、引用越界和提交重复执行。
 * 测试只使用内存对象，不访问真实模型、Redis 或用户数据。
 */
class AnswerBoundaryTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ModelService models = mock(ModelService.class);
    private final ContextBuilderNode builder = new ContextBuilderNode(json, mock(AttachmentService.class), null);
    private final CommitNode commit = new CommitNode(null);

    /** 模拟兼容流分别接收处理进度和正文，方便判断在提交前是否有数据泄露。 */
    private static class Sink implements ModelCallContext.ProgressOutput {
        final List<String> stages = new ArrayList<>();
        final List<String> answers = new ArrayList<>();

        /** 进度不计入回答。 */
        @Override public void progress(String stage) { stages.add(stage); }

        /** 只记录真正发送的正文片段。 */
        @Override public void accept(String text) { answers.add(text); }
    }

    /** 创建一轮含一条知识证据的状态，故意使用不能对外公开的草稿。 */
    private Map<String, Object> input() {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("graphVersion", "v2");
        state.put("message", "第三章在讲什么");
        state.put("provider", "DEEPSEEK");
        state.put("model", "test");
        state.put("turnId", "test-turn");
        state.put("draft", "不应外发的未校对草稿");
        state.put("evidence", List.of(Map.of("title", "测试书", "quoteText", "第三章讲述检索")));
        return state;
    }

    /** 只有命中才校对、始终校对和关闭三种策略分别测试。 */
    @Test void selectReviewUsingEvidenceAfterTrimming() throws Exception {
        Map<String, Object> state = input();
        assertEquals(true, builder.apply(new AgentState(state)).get("reviewRequired"));
        state.put("reviewMode", "OFF");
        assertEquals(false, builder.apply(new AgentState(state)).get("reviewRequired"));
        state.put("evidence", List.of());
        state.put("reviewMode", "EVIDENCE");
        assertEquals(false, builder.apply(new AgentState(state)).get("reviewRequired"));
        state.put("reviewMode", "ALWAYS");
        assertEquals(true, builder.apply(new AgentState(state)).get("reviewRequired"));
    }

    /** 必需的知识和记忆在预算裁剪后仍须存在，否则不能继续调用回答模型。 */
    @Test void missingRequiredItemsRouteToClarification() throws Exception {
        for (String key : List.of("knowledgeRequired", "memoryRequired")) {
            Map<String, Object> state = input();
            state.put("dpl", Map.of(key, true));
            state.put("evidence", List.of("长".repeat(30000)));
            state.put("memories", List.of("长".repeat(30000)));
            Map<String, Object> next = builder.apply(new AgentState(state));
            assertTrue(next.containsKey("clarification"));
            assertFalse(next.containsKey("prepared"));
            assertEquals("REQUIRED_MISSING", ((Map<?, ?>) next.get("build")).get("status"));
        }
    }

    /** 模拟校对模型出错，校对前后都不能发送原稿，提交后只发出一次失败说明。 */
    @Test void verificationFailureCannotLeakDraft() throws Exception {
        Map<String, Object> state = input();
        state.putAll(builder.apply(new AgentState(state)));
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenThrow(new IllegalStateException("模拟失败"));
        Sink sink = new Sink();
        try (ModelCallContext ignored = ModelCallContext.open(sink, null, false, false)) {
            ModelCallContext.progress("verifying");
            state.putAll(new VerifierNode(models, json).apply(new AgentState(state)));
            assertEquals(List.of("verifying"), sink.stages);
            assertTrue(sink.answers.isEmpty());
            assertEquals("FAILED", ((Map<?, ?>) state.get("verify")).get("status"));
            state.putAll(commit.apply(new AgentState(state)));
            assertEquals(List.of(state.get("response")), sink.answers);
            assertFalse(sink.answers.toString().contains("草稿"));
            assertThrows(IllegalStateException.class, new Executable() {
                /** 重放同一轮提交不会再次发送正文。 */
                @Override public void execute() { commit.apply(new AgentState(state)); }
            });
            assertEquals(1, sink.answers.size());
        }
    }

    /** 模型给出不存在的资料下标时，在发出首个字之前拒绝本轮回答。 */
    @Test void rejectWrongCitationBeforeSending() throws Exception {
        Map<String, Object> state = input();
        state.putAll(builder.apply(new AgentState(state)));
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenReturn("答案见[资料#2]");
        Sink sink = new Sink();
        try (ModelCallContext ignored = ModelCallContext.open(sink, null, false, false)) {
            state.putAll(new VerifierNode(models, json).apply(new AgentState(state)));
            assertThrows(IllegalStateException.class, new Executable() {
                /** 确保校对通过也不能绕过确定性的下标验证。 */
                @Override public void execute() { commit.apply(new AgentState(state)); }
            });
            assertTrue(sink.answers.isEmpty());
        }
    }
}
