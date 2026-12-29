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
    /**
     * 删除或清理技能节点测试操作。
     */
    @AfterEach void clear() { ConsoleContext.clear(); }

    /**
     * 验证没有显式指定或规划技能时，技能节点不调用技能选择服务。
     */
    @Test void noPlannedSkillDoesNotRunKeywordOrModelSelection() {
        SkillRuntimeService skills = mock(SkillRuntimeService.class);
        SkillNode node = new SkillNode(skills, mock(PermissionService.class));
        Map<String, Object> result = node.apply(new AgentState(Map.of("agentId", 1L, "message", "你好", "dpl", Map.of())));
        assertEquals(0L, result.get("skillRunId"));
        verifyNoInteractions(skills);
    }

    /**
     * 验证规划器选中技能时，节点使用已授权的规划技能选择路径。
     */
    @Test void plannedSkillUsesTheAuthorizedPlanningPath() {
        SkillRuntimeService skills = mock(SkillRuntimeService.class);
        when(skills.selectPlanned(anyLong(), anyLong(), anyString(), anyString(), eq("summary"), anyString(), anyString()))
                .thenReturn(Map.of("runId", 8L, "code", "summary", "knowledgeMode", "OFF", "memoryMode", "OFF"));
        SkillNode node = new SkillNode(skills, mock(PermissionService.class));
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        state.put("agentId", 1L); state.put("userKey", "user-a"); state.put("message", "总结");
        state.put("dpl", Map.of("skillCode", "summary", "useKnowledge", false, "useMemory", false));
        assertEquals(8L, node.apply(new AgentState(state)).get("skillRunId"));
        verify(skills).selectPlanned(anyLong(), anyLong(), anyString(), anyString(), eq("summary"), anyString(), anyString());
        verify(skills, never()).select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    /**
     * 验证技能要求知识和记忆时进入上下文分支，技能正文不保存在返回状态中。
     */
    @Test void requiredResourcesAreRoutedAndInstructionsStayOutOfState() {
        SkillRuntimeService skills = mock(SkillRuntimeService.class);
        when(skills.select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Map.of("runId", 8L, "code", "summary", "markdown", "secret instructions",
                        "knowledgeMode", "REQUIRE", "memoryMode", "REQUIRE"));
        SkillNode node = new SkillNode(skills, mock(PermissionService.class));
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        input.put("agentId", 1L); input.put("userKey", "user-a"); input.put("message", "总结");
        input.put("requestedSkillCode", "summary");
        input.put("knowledgeId", 2L); input.put("hasMemoryMounts", true);
        input.put("dpl", Map.of("useKnowledge", false, "useMemory", false));
        Map<String, Object> result = node.apply(new AgentState(input));
        assertEquals("CONTEXT", result.get("route"));
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) result.get("dpl")).get("useKnowledge")));
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) result.get("dpl")).get("useMemory")));
        assertFalse(((Map<?, ?>) result.get("skill")).containsKey("markdown"));
        verify(skills).validateInput(eq(8L), eq(1L), isNull());
    }

    /**
     * 验证技能要求知识库但智能体未绑定时抛出异常并结束失败运行记录。
     */
    @Test void missingRequiredKnowledgeFailsClosed() {
        final SkillRuntimeService skills = mock(SkillRuntimeService.class);
        when(skills.select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Map.of("runId", 9L, "code", "summary", "knowledgeMode", "REQUIRE", "memoryMode", "OFF"));
        final SkillNode node = new SkillNode(skills, mock(PermissionService.class));
        final AgentState state = new AgentState(Map.of("agentId", 1L, "userKey", "user-a", "message", "总结", "requestedSkillCode", "summary", "dpl", Map.of()));
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { node.apply(state); } });
        verify(skills).finish(eq(9L), eq(false), anyString());
    }
}
