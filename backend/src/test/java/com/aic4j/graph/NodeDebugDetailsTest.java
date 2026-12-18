package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.service.ModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.Test;

/** 调试记录来自真实节点调用，且不重复调用模型。 */
class NodeDebugDetailsTest {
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
