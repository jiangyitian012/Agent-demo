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
        KnowledgeManagementService knowledge = mock(KnowledgeManagementService.class);
        MemoryManagementService memory = mock(MemoryManagementService.class);
        when(knowledge.recall(any())).thenReturn(Map.of("hits", List.of(Map.of("chunkId", 1)), "degradeReason", "", "resultStatus", "HIT", "recallMode", "MILVUS"));
        when(memory.recallForDebug(anyLong(), anyString(), anyMap(), anyString())).thenReturn(
                Map.of("memories", List.of("相关记忆"), "libraries", List.of(Map.of("ranking",
                        Map.of("mode", "LEXICAL", "reason", "向量模型不可用，使用文本排序")))));
        Map<String, Object> output = new ContextNode(knowledge, memory, new ObjectMapper()).apply(new AgentState(input));
        ArgumentCaptor<JsonNode> capture = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge).recall(capture.capture());
        assertEquals("Agent 的组成分别有什么作用？", capture.getValue().path("queryText").asText());
        verify(memory).recallForDebug(eq(7L), eq("甲"), anyMap(), eq("Agent 的组成分别有什么作用？\n它们分别有什么作用？"));
        assertEquals(List.of("相关记忆"), output.get("memories"));
        Map<?, ?> retrieval = (Map<?, ?>) output.get("retrieval");
        assertEquals("LEXICAL", retrieval.get("memoryMode"));
        assertTrue(String.valueOf(retrieval.get("memoryReason")).contains("不可用"));
    }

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

    @Test
    void zeroHistoryAndLongInputProduceBoundedSearchQuery() throws Exception {
        NluNode node = new NluNode(mock(ModelService.class), new ObjectMapper());
        String input = "前".repeat(2300) + "结尾问题";
        Map<String, Object> state = Map.of("message", input, "provider", "DEMO", "historyTurns", 0,
                "history", List.of(Map.of("role", "user", "content", "不应使用的历史")));
        Map<?, ?> nlu = (Map<?, ?>) node.apply(new AgentState(state)).get("nlu");
        String query = (String) nlu.get("searchQuery");
        assertTrue(query.length() <= 2000); assertTrue(query.endsWith("结尾问题"));
        assertFalse(query.contains("不应使用的历史"));
    }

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

    @Test
    void nlgExposesTheSameMessagesSentToModel() throws Exception {
        ModelService model = mock(ModelService.class);
        when(model.chatMessages(anyString(), anyString(), anyString(), anyList())).thenReturn("回答");
        NlgNode node = new NlgNode(model, new ObjectMapper(), mock(AgentPluginService.class), new com.aic4j.service.impl.AttachmentServiceImpl(null));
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

    @Test
    void nlgKeepsNativeRolesAndCurrentQuestionWithinBudget() throws Exception {
        ModelService model = mock(ModelService.class);
        when(model.chatMessages(anyString(), anyString(), anyString(), anyList())).thenReturn("回答");
        NlgNode node = new NlgNode(model, new ObjectMapper(), mock(AgentPluginService.class), new com.aic4j.service.impl.AttachmentServiceImpl(null));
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

    @Test
    void dplUsesPersonalAndDocumentIntentWithoutDroppingMixedQuestions() {
        DplNode dpl = new DplNode();
        Map<String, Object> input = new java.util.LinkedHashMap<String, Object>();
        input.put("knowledgeId", 8L); input.put("hasMemoryMounts", true);
        input.put("message", "我以前喜欢什么讲解语言？");
        Map<?, ?> plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(false, plan.get("useKnowledge")); assertEquals(true, plan.get("useMemory"));
        input.put("message", "我现在喜欢什么讲解语言？");
        plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(false, plan.get("useKnowledge")); assertEquals(true, plan.get("useMemory"));
        input.put("message", "我现在想学习 LangGraph4j 如何配置？");
        plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(true, plan.get("useKnowledge")); assertEquals(true, plan.get("useMemory"));
        input.put("message", "结合我的偏好讲解书中的记忆系统");
        plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(true, plan.get("useKnowledge")); assertEquals(true, plan.get("useMemory"));
        input.put("message", "Agent 核心是什么？我喜欢什么茶？");
        plan = (Map<?, ?>) dpl.apply(new AgentState(input)).get("dpl");
        assertEquals(true, plan.get("useKnowledge")); assertEquals(true, plan.get("useMemory"));
    }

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
