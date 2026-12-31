package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.service.ModelService;
import com.aic4j.service.AgentPluginService;
import com.aic4j.service.AttachmentService;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.mockito.ArgumentCaptor;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.Test;

/** 调试记录来自真实节点调用，且不重复调用模型。 */
class NodeDebugDetailsTest {
    /**
     * 验证追问改写词进入知识检索，独立的记忆查询词进入记忆召回，并记录实际降级模式。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void rewrittenFollowupIsUsedForKnowledgeAndMemory() throws Exception {
        ModelService model = mock(ModelService.class);
        when(model.chat(anyString(), anyString(), anyString(), anyString())).thenReturn(
                "{\"intent\":\"QUESTION\",\"entities\":{},\"searchQuery\":\"Agent 的组成分别有什么作用？\"}");
        NluNode nlu = new NluNode(model, new ObjectMapper());
        List<Map<String, String>> history = List.of(Map.of("role", "user", "content", "Agent 的组成是什么？"),
                Map.of("role", "assistant", "content", "LLM、上下文和工具。"));
        Map<String, Object> input = new java.util.LinkedHashMap<String, Object>();
        input.put("message", "它们分别有什么作用？"); input.put("provider", "DEEPSEEK"); input.put("model", "test");
        input.put("history", history); input.put("historyTurns", 1); input.put("knowledgeId", 12L);
        input.put("agentId", 7L); input.put("userKey", "甲"); input.put("hasMemoryMounts", true);
        input.putAll(nlu.apply(new AgentState(input)));
        input.put("dpl", Map.of("useKnowledge", true, "useMemory", true,
                "query", "Agent 的组成分别有什么作用？", "memoryQuery", "Agent 的组成分别有什么作用？\n它们分别有什么作用？"));
        KnowledgeManagementService knowledge = mock(KnowledgeManagementService.class);
        MemoryManagementService memory = mock(MemoryManagementService.class);
        when(knowledge.recall(any())).thenReturn(Map.of("hits", List.of(Map.of("chunkId", 1)), "degradeReason", "", "resultStatus", "HIT", "recallMode", "MILVUS"));
        when(memory.recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean())).thenReturn(
                Map.of("memories", List.of("相关记忆"), "libraries", List.of(Map.of("ranking",
                        Map.of("mode", "LEXICAL", "reason", "向量模型不可用，使用文本排序")))));
        Map<String, Object> output = new ContextNode(knowledge, memory, new ObjectMapper()).apply(new AgentState(input));
        ArgumentCaptor<JsonNode> capture = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge).recall(capture.capture());
        assertEquals("Agent 的组成分别有什么作用？", capture.getValue().path("queryText").asText());
        verify(memory).recallForDebug(eq(7L), eq("甲"), anyMap(), eq("Agent 的组成分别有什么作用？\n它们分别有什么作用？"), eq(false));
        assertEquals(List.of("相关记忆"), output.get("memories"));
        Map<?, ?> retrieval = (Map<?, ?>) output.get("retrieval");
        assertEquals("LEXICAL", retrieval.get("memoryMode"));
        assertTrue(String.valueOf(retrieval.get("memoryReason")).contains("不可用"));
    }

    /**
     * 验证改写查询未命中时，知识检索最多再使用用户原话重试一次。
     */
    @Test
    void noHitForRewrittenQueryRetriesTheOriginalOnce() {
        KnowledgeManagementService knowledge = mock(KnowledgeManagementService.class);
        MemoryManagementService memory = mock(MemoryManagementService.class);
        when(knowledge.recall(any())).thenReturn(
                Map.of("hits", List.of(), "resultStatus", "NO_HIT", "recallMode", "HYBRID"),
                Map.of("hits", List.of(Map.of("chunkId", 99)), "resultStatus", "HIT", "recallMode", "HYBRID"));
        Map<String, Object> state = new java.util.LinkedHashMap<String, Object>();
        state.put("message", "原始问题"); state.put("knowledgeId", 8L);
        state.put("dpl", Map.of("useKnowledge", true, "query", "改写问题"));
        Map<String, Object> result = new ContextNode(knowledge, memory, new ObjectMapper()).apply(new AgentState(state));
        assertEquals("HIT", ((Map<?, ?>) result.get("retrieval")).get("knowledgeStatus"));
        assertEquals(2, ((List<?>) ((Map<?, ?>) result.get("retrieval")).get("knowledgeAttempts")).size());
        assertEquals(99, ((Map<?, ?>) ((List<?>) result.get("evidence")).get(0)).get("chunkId"));
        verify(knowledge, times(2)).recall(any());
    }

    /** 改写的记忆查询没有命中时，以原话在相同用户及历史范围内补查。 */
    @Test
    void missingRewrittenMemoryUsesOriginalWithoutChangingIdentity() {
        KnowledgeManagementService knowledge = mock(KnowledgeManagementService.class);
        MemoryManagementService memory = mock(MemoryManagementService.class);
        when(memory.recallForDebug(eq(7L), eq("甲"), anyMap(), anyString(), eq(false)))
                .thenReturn(Map.of("memories", List.of(), "libraries", List.of()),
                        Map.of("memories", List.of("原话记忆"), "libraries", List.of()));
        Map<String, Object> state = new java.util.LinkedHashMap<String, Object>();
        state.put("agentId", 7L); state.put("userKey", "甲"); state.put("hasMemoryMounts", true);
        state.put("message", "original question");
        state.put("dpl", Map.of("useMemory", true, "memoryQuery", "改写查询"));
        Map<String, Object> result = new ContextNode(knowledge, memory, new ObjectMapper()).apply(new AgentState(state));
        assertEquals(List.of("原话记忆"), result.get("memories"));
        verify(memory).recallForDebug(eq(7L), eq("甲"), anyMap(), eq("改写查询"), eq(false));
        verify(memory).recallForDebug(eq(7L), eq("甲"), anyMap(), eq("original question"), eq(false));
        assertEquals(2, ((List<?>) ((Map<?, ?>) result.get("retrieval")).get("memoryAttempts")).size());
    }

    /**
     * 验证演示模式不会把每条普通输入都强制改写成检索问题。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void demoModeDoesNotTurnEveryInputIntoASearchQuery() throws Exception {
        NluNode node = new NluNode(mock(ModelService.class), new ObjectMapper());
        String input = "前".repeat(2300) + "结尾问题";
        Map<String, Object> state = Map.of("message", input, "provider", "DEMO", "historyTurns", 0,
                "history", List.of(Map.of("role", "user", "content", "不应使用的历史")));
        Map<?, ?> nlu = (Map<?, ?>) node.apply(new AgentState(state)).get("nlu");
        String query = (String) nlu.get("searchQuery");
        assertEquals("", query);
    }

    /**
     * 验证 NLU 调试明细保存实际使用的提示词与模型原始响应。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void nluRetainsTheActualPromptAndRawResponse() throws Exception {
        ModelService model = mock(ModelService.class);
        String response =
                "{\"intent\":\"QUESTION\",\"summary\":\"测试\",\"sentiment\":\"NEUTRAL\",\"entities\":{}}";
        when(model.chat(anyString(), anyString(), anyString(), anyString())).thenReturn(response);
        NluNode node = new NluNode(model, new ObjectMapper());
        AgentState state =
                new AgentState(
                        Map.of(
                                "message",
                                "测试？",
                                "provider",
                                "DEEPSEEK",
                                "model",
                                "test-model",
                                "debugMode",
                                true));
        Map<String, Object> updates = node.apply(state);
        Map<?, ?> detail = (Map<?, ?>) updates.get("nluDetail");
        assertEquals(response, detail.get("rawResponse"));
        assertEquals("测试？", detail.get("modelInput"));
        assertTrue(String.valueOf(detail.get("systemPrompt")).contains("intent"));
        verify(model, times(1)).chat(eq("DEEPSEEK"), eq("test-model"), anyString(), eq("测试？"));
    }

    /**
     * 验证 NLG 调试信息展示的消息与实际发送给模型的消息一致。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void nlgExposesTheSameMessagesSentToModel() throws Exception {
        ModelService model = mock(ModelService.class);
        when(model.chatMessages(anyString(), anyString(), anyString(), anyList())).thenReturn("回答");
        NlgNode node = new NlgNode(model, new ObjectMapper(), mock(AgentPluginService.class), new com.aic4j.service.impl.knowledge.AttachmentServiceImpl(null));
        AgentState state =
                new AgentState(
                        Map.of(
                                "provider",
                                "DEEPSEEK",
                                "model",
                                "test-model",
                                "systemPrompt",
                                "系统提示",
                                "debugMode",
                                true));
        Map<String, Object> updates = node.apply(state);
        Map<?, ?> detail = (Map<?, ?>) updates.get("nlgDetail");
        assertTrue(String.valueOf(detail.get("systemPrompt")).startsWith("系统提示"));
        assertEquals("回答", detail.get("rawResponse"));
        @SuppressWarnings("unchecked")
        List<Map<String, String>> actualMessages = (List<Map<String, String>>) detail.get("modelMessages");
        verify(model, times(1)).chatMessages(eq("DEEPSEEK"), eq("test-model"),
                eq((String) detail.get("systemPrompt")), eq(actualMessages));
    }

    /** 完整条目超过预算时保留命中片段并明确提示，不能悄悄声称已读全文。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    @Test
    void longUnitFallsBackToMatchedExcerptAndReportsPartialContext() throws Exception {
        ModelService model = mock(ModelService.class);
        when(model.chat(eq("DEMO"), anyString(), anyString(), anyString())).thenReturn("参考片段回答");
        NlgNode node = new NlgNode(model, new ObjectMapper(), mock(AgentPluginService.class), new com.aic4j.service.impl.knowledge.AttachmentServiceImpl(null));
        Map<String, Object> hit = new java.util.LinkedHashMap<String, Object>();
        hit.put("unitId", 301L); hit.put("unitStatus", "EXPANDED");
        hit.put("quoteText", "完整条目".repeat(2000)); hit.put("matchedQuoteText", "命中的关键步骤");
        Map<String, Object> input = new java.util.LinkedHashMap<String, Object>();
        input.put("provider", "DEMO"); input.put("model", "demo"); input.put("message", "如何操作？");
        input.put("evidence", List.of(hit));
        Map<String, Object> output = node.apply(new AgentState(input));
        List<?> evidence = (List<?>) output.get("evidence");
        assertEquals(1, evidence.size());
        Map<?, ?> selected = (Map<?, ?>) evidence.get(0);
        assertEquals("PARTIAL_TO_MODEL", selected.get("unitStatus"));
        assertEquals("命中的关键步骤", selected.get("quoteText"));
        assertTrue(String.valueOf(((Map<?, ?>) output.get("retrieval")).get("knowledgeBudgetNote")).contains("超出"));
    }

    /**
     * 验证 NLG 在预算限制下保留原生消息角色和当前问题。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void nlgKeepsNativeRolesAndCurrentQuestionWithinBudget() throws Exception {
        ModelService model = mock(ModelService.class);
        when(model.chatMessages(anyString(), anyString(), anyString(), anyList())).thenReturn("回答");
        NlgNode node = new NlgNode(model, new ObjectMapper(), mock(AgentPluginService.class), new com.aic4j.service.impl.knowledge.AttachmentServiceImpl(null));
        List<Map<String, String>> history = List.of(
                Map.of("role", "user", "content", "第一问"),
                Map.of("role", "assistant", "content", "第一答"),
                Map.of("role", "user", "content", "继续解释"));
        Map<String, Object> state = new java.util.LinkedHashMap<String, Object>();
        state.put("provider", "DEEPSEEK"); state.put("model", "test");
        state.put("message", "继续解释"); state.put("history", history); state.put("debugMode", true);
        state.put("evidence", List.of(Map.of("title", "书籍", "quoteText", "证据")));
        Map<?, ?> detail = (Map<?, ?>) node.apply(new AgentState(state)).get("nlgDetail");
        List<?> messages = (List<?>) detail.get("modelMessages");
        assertEquals(3, messages.size());
        assertEquals("user", ((Map<?, ?>) messages.get(0)).get("role"));
        assertEquals("assistant", ((Map<?, ?>) messages.get(1)).get("role"));
        assertTrue(String.valueOf(((Map<?, ?>) messages.get(2)).get("content")).contains("继续解释"));
        assertTrue(((Number) detail.get("estimatedInputTokens")).intValue()
                <= ((Number) detail.get("maxEstimatedInputTokens")).intValue());
    }

    /**
     * 验证 DPL 按语义计划选择资源，不根据用户原话的关键词强行路由。
     */
    @Test
    void dplUsesTheSemanticPlanInsteadOfMatchingUserWording() {
        SemanticRoutePlanner planner = mock(SemanticRoutePlanner.class);
        when(planner.plan(any())).thenReturn(Map.of("useKnowledge", false, "useMemory", false,
                "planningStatus", "MODEL_TOOL", "toolIds", List.of()));
        DplNode dpl = new DplNode(planner);
        Map<String, Object> input = new java.util.LinkedHashMap<String, Object>();
        input.put("knowledgeId", 8L); input.put("hasMemoryMounts", true);
        input.put("message", "我平常喜欢吃重辣、多麻的川菜食品");
        Map<?, ?> plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(false, plan.get("useKnowledge")); assertEquals(false, plan.get("useMemory"));
        when(planner.plan(any())).thenReturn(Map.of("useKnowledge", true, "useMemory", true,
                "planningStatus", "MODEL_TOOL", "toolIds", List.of()));
        input.put("message", "用我的口味帮我推荐两道菜");
        plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(true, plan.get("useKnowledge")); assertEquals(true, plan.get("useMemory"));
    }

    /**
     * 验证历史摘录必须启用且短期记忆轮数不为零时才进入上下文。
     */
    @Test
    void earlierConversationExcerptsAreOptInAndDisabledAtZeroTurns() {
        DstNode dst = new DstNode();
        List<Map<String, String>> history = List.of(
                Map.of("role", "user", "content", "第一轮用户原话"),
                Map.of("role", "assistant", "content", "第一轮助手回复"),
                Map.of("role", "user", "content", "第二轮用户原话"),
                Map.of("role", "assistant", "content", "第二轮助手回复"));
        Map<String, Object> input = new java.util.LinkedHashMap<String, Object>();
        input.put("history", history); input.put("historyTurns", 1); input.put("message", "第三轮");
        input.put("historyArchiveEnabled", true);
        Map<String, Object> output = dst.apply(new AgentState(input));
        assertTrue(output.get("historyArchive").toString().contains("第一轮用户原话"));
        assertFalse(output.get("history").toString().contains("第一轮用户原话"));
        input.put("historyTurns", 0); input.put("historyArchive", output.get("historyArchive"));
        output = dst.apply(new AgentState(input));
        assertTrue(((List<?>) output.get("historyArchive")).isEmpty());
    }
}
