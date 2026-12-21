package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.aic4j.security.ConsoleContext;
import com.aic4j.service.PermissionService;
import com.aic4j.service.SkillRuntimeService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 技能资源策略只调整已授权智能体的检索计划。 */
class SkillNodeTest {
    @AfterEach void clear() { ConsoleContext.clear(); }

    @Test void requiredResourcesAreRoutedAndInstructionsStayOutOfState() {
        SkillRuntimeService skills = mock(SkillRuntimeService.class);
        when(skills.select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Map.of("runId", 8L, "code", "summary", "markdown", "secret instructions",
                        "knowledgeMode", "REQUIRE", "memoryMode", "REQUIRE"));
        SkillNode node = new SkillNode(skills, mock(PermissionService.class));
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        input.put("agentId", 1L); input.put("userKey", "user-a"); input.put("message", "总结");
        input.put("knowledgeId", 2L); input.put("hasMemoryMounts", true);
        input.put("dpl", Map.of("useKnowledge", false, "useMemory", false));
        Map<String, Object> result = node.apply(new AgentState(input));
        assertEquals("CONTEXT", result.get("route"));
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) result.get("dpl")).get("useKnowledge")));
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) result.get("dpl")).get("useMemory")));
        assertFalse(((Map<?, ?>) result.get("skill")).containsKey("markdown"));
        verify(skills).validateInput(eq(8L), eq(1L), isNull());
    }

    @Test void missingRequiredKnowledgeFailsClosed() {
        final SkillRuntimeService skills = mock(SkillRuntimeService.class);
        when(skills.select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Map.of("runId", 9L, "code", "summary", "knowledgeMode", "REQUIRE", "memoryMode", "OFF"));
        final SkillNode node = new SkillNode(skills, mock(PermissionService.class));
        final AgentState state = new AgentState(Map.of("agentId", 1L, "userKey", "user-a", "message", "总结", "dpl", Map.of()));
        assertThrows(IllegalArgumentException.class, new Executable() { public void execute() { node.apply(state); } });
        verify(skills).finish(eq(9L), eq(false), anyString());
    }
}
