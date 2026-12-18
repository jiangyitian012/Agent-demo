package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.service.ModelService;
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
        when(knowledge.recall(any())).thenReturn(Map.of("hits", List.of(), "degradeReason", "", "resultStatus", "NO_HIT", "recallMode", "MILVUS"));
        when(memory.recall(anyLong(), anyString(), anyMap(), anyString())).thenReturn(List.of("相关记忆"));
        Map<String, Object> output = new ContextNode(knowledge, memory, new ObjectMapper()).apply(new AgentState(input));
        ArgumentCaptor<JsonNode> capture = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge).recall(capture.capture());
        assertEquals("Agent 的组成分别有什么作用？", capture.getValue().path("queryText").asText());
        verify(memory).recall(eq(7L), eq("甲"), anyMap(), eq("Agent 的组成分别有什么作用？"));
        assertEquals(List.of("相关记忆"), output.get("memories"));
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
        when(model.chat(anyString(), anyString(), anyString(), anyString())).thenReturn("回答");
        NlgNode node = new NlgNode(model, new ObjectMapper());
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
        assertEquals("系统提示", detail.get("systemPrompt"));
        assertEquals("回答", detail.get("rawResponse"));
        verify(model, times(1))
                .chat(
                        eq("DEEPSEEK"),
                        eq("test-model"),
                        eq("系统提示"),
                        eq((String) detail.get("modelInput")));
    }
}
