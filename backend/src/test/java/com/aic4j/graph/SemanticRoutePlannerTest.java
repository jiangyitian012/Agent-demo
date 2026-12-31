package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import com.aic4j.entity.Knowledge;
import com.aic4j.mapper.KnowledgeMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.AgentPluginService;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.ModelService;
import com.aic4j.service.PermissionService;
import com.aic4j.service.SkillRuntimeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.AgentStateFactory;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.action.EdgeAction;
import org.bsc.langgraph4j.checkpoint.MemorySaver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 验证真实的语义计划、执行边界及失败时的资源隔离。 */
class SemanticRoutePlannerTest {
    /**
     * 后端数据或处理对象，负责承载Factory相关信息。
     */
    private static class Factory implements AgentStateFactory<AgentState> {
        /**
         * 执行当前操作并返回处理结果。
         * @param state 当前图共享状态。
         * @return 返回本次处理得到的Factory操作对象或结果。
         */
        public AgentState apply(Map<String, Object> state) { return new AgentState(state); }
    }
    /**
     * 后端数据或处理对象，负责承载路由相关信息。
     */
    private static class Route implements EdgeAction<AgentState> {
        /**
         * 执行当前操作并返回处理结果。
         * @param state 当前图共享状态。
         * @return 返回处理后的路由操作文本或标识。
         */
        public String apply(AgentState state) { return state.<String>value("route").orElse("DIRECT"); }
    }
    private final ModelService models = mock(ModelService.class);
    private final KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
    private final MemoryManagementService memory = mock(MemoryManagementService.class);
    private final AgentPluginService plugins = mock(AgentPluginService.class);
    private final SkillRuntimeService skills = mock(SkillRuntimeService.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final SemanticRoutePlanner planner = new SemanticRoutePlanner(models, knowledgeMapper, memory,
            plugins, skills, permissions, json);

    /**
     * 执行语义路由规划器测试类操作处理并返回相应结果。
     */
    @BeforeEach void prepare() {
        Knowledge item = new Knowledge(); item.id = 8L; item.name = "运营资料"; item.description = "回答资料相关的问题";
        when(knowledgeMapper.selectById(8L)).thenReturn(item);
        when(memory.mounts(7L)).thenReturn(List.of(Map.of("name", "用户记忆", "usageHint", "用户长期偏好")));
        when(skills.planningDirectory(anyLong(), anyLong())).thenReturn(List.of());
        when(plugins.forAccess(anyLong(), anyLong())).thenReturn(List.of());
    }

    /**
     * 删除或清理语义路由规划器测试类操作。
     */
    @AfterEach void clear() { ConsoleContext.clear(); }

    /**
     * 处理输入相关数据，并返回处理结果。
     * @param message 当前用户输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    private Map<String, Object> input(String message) {
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        state.put("message", message); state.put("provider", "DEEPSEEK"); state.put("model", "test");
        state.put("agentId", 7L); state.put("knowledgeId", 8L); state.put("hasMemoryMounts", true);
        state.put("userKey", "user-one"); state.put("historyTurns", 6);
        state.put("history", List.of(Map.of("role", "user", "content", message)));
        return state;
    }

    /**
     * 处理call相关数据，并返回处理结果。
     * @param name 对象名称。
     * @param arguments 工具调用参数。
     * @return 返回本次操作生成的结果字段映射。
     */
    private Map<String, Object> call(String name, String arguments) {
        return Map.of("function", Map.of("name", name, "arguments", arguments));
    }

    /**
     * 验证单纯陈述个人信息时，资源规划可以不选择任何外部能力。
     */
    @Test void personalStatementCanReturnNoResourceCalls() {
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", "{\"useKnowledge\":false,\"useMemory\":false}"))));
        Map<String, Object> state = input("我平常喜欢吃重辣、多麻的川菜食品");
        Map<String, Object> updates = new DplNode(planner).apply(new AgentState(state));
        assertEquals("DIRECT", updates.get("route"));
        Map<?, ?> plan = (Map<?, ?>) updates.get("dpl");
        assertEquals(false, plan.get("useKnowledge")); assertEquals(false, plan.get("useMemory"));
        assertEquals("NOT_REQUIRED", plan.get("knowledgeStatus"));
        state.putAll(updates);
        KnowledgeManagementService retrieval = mock(KnowledgeManagementService.class);
        new ContextNode(retrieval, memory, json).apply(new AgentState(state));
        verifyNoInteractions(retrieval);
        verify(memory, never()).recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean());
        verify(skills, never()).select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    /**
     * 验证规划器读取智能体用途描述，但不向规划模型发送用户身份标识。
     */
    @Test void planningUsesAgentDescriptionWithoutSendingTheUserIdentity() {
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", "{\"useKnowledge\":false,\"useMemory\":false}"))));
        Map<String, Object> state = input("你好"); state.put("agentName", "资料助手");
        state.put("agentDescription", "依据授权资料协助用户");
        planner.plan(new AgentState(state));
        @SuppressWarnings("unchecked") org.mockito.ArgumentCaptor<List<Map<String, Object>>> capture =
                org.mockito.ArgumentCaptor.forClass((Class) List.class);
        verify(models).toolPlan(anyString(), anyString(), capture.capture(), anyList());
        String sent = capture.getValue().toString();
        assertTrue(sent.contains("依据授权资料协助用户"));
        assertFalse(sent.contains("user-one"));
    }

    /**
     * 验证真实图处理个人陈述时不调用知识、记忆或其他资源。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void realLangGraphRunsPersonalStatementWithoutCallingAnyResource() throws Exception {
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenReturn(
                "{\"intent\":\"用户偏好\",\"summary\":\"喜欢重辣多麻\",\"entities\":{\"口味\":\"重辣多麻\"}}");
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", "{\"useKnowledge\":false,\"useMemory\":false}"))));
        when(models.chatMessages(anyString(), anyString(), anyString(), anyList())).thenReturn("好的，我知道了。");
        KnowledgeManagementService retrieval = mock(KnowledgeManagementService.class);
        StateGraph<AgentState> builder = new StateGraph<AgentState>(new Factory());
        builder.addNode("nlu", node_async(new NluNode(models, json)));
        builder.addNode("dst", node_async(new DstNode()));
        builder.addNode("dpl", node_async(new DplNode(planner)));
        builder.addNode("skill", node_async(new SkillNode(skills, permissions)));
        builder.addNode("context", node_async(new ContextNode(retrieval, memory, json)));
        builder.addNode("nlg", node_async(new NlgNode(models, json, plugins,
                new com.aic4j.service.impl.knowledge.AttachmentServiceImpl(null), skills)));
        builder.addEdge(START, "nlu"); builder.addEdge("nlu", "dst"); builder.addEdge("dst", "dpl");
        builder.addEdge("dpl", "skill");
        builder.addConditionalEdges("skill", edge_async(new Route()), Map.of("CONTEXT", "context", "DIRECT", "nlg"));
        builder.addEdge("context", "nlg"); builder.addEdge("nlg", END);
        Map<String, Object> state = input("我平常喜欢吃重辣、多麻的川菜食品");
        state.put("history", List.of());
        AgentState result = builder.compile(CompileConfig.builder().checkpointSaver(new MemorySaver()).build())
                .invoke(state, RunnableConfig.builder().threadId("semantic-route-test").build()).orElseThrow();
        assertEquals("好的，我知道了。", result.data().get("response"));
        assertEquals("DIRECT", result.data().get("route"));
        verifyNoInteractions(retrieval);
        verify(memory, never()).recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean());
        verify(skills, never()).select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
        verify(plugins, never()).run(anyLong(), anyString(), anyString(), anyString(), anyString(), anyMap(), anyLong(), anyBoolean(), anyList());
    }

    /**
     * 验证组合任务可同时选择模型规划出的知识库和长期记忆。
     */
    @Test void mixedRequestUsesBothModelSelectedResources() {
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", "{\"useKnowledge\":true,\"knowledgeQuery\":\"推荐菜品\",\"useMemory\":true,\"memoryQuery\":\"用户口味偏好\",\"includeHistory\":true,\"toolIds\":[\"knowledge_search\",\"memory_search\"]}"))));
        Map<String, Object> state = input("结合我的口味帮我推荐菜品");
        Map<String, Object> updates = new DplNode(planner).apply(new AgentState(state));
        assertEquals("CONTEXT", updates.get("route"));
        Map<?, ?> plan = (Map<?, ?>) updates.get("dpl");
        assertEquals("推荐菜品", plan.get("query")); assertEquals("用户口味偏好", plan.get("memoryQuery"));
        assertEquals(true, plan.get("includeHistoricalMemory"));
        assertEquals(List.of(), plan.get("toolIds"));
        state.putAll(updates);
        KnowledgeManagementService retrieval = mock(KnowledgeManagementService.class);
        when(retrieval.recall(any())).thenReturn(Map.of("hits", List.of(), "resultStatus", "NO_HIT", "recallMode", "HYBRID"));
        when(memory.recallForDebug(eq(7L), eq("user-one"), anyMap(), eq("用户口味偏好"), eq(true)))
                .thenReturn(Map.of("memories", List.of("用户口味记录"), "libraries", List.of()));
        new ContextNode(retrieval, memory, json).apply(new AgentState(state));
        verify(retrieval, atLeastOnce()).recall(any());
        verify(memory).recallForDebug(eq(7L), eq("user-one"), anyMap(), eq("用户口味偏好"), eq(true));
    }

    /**
     * 验证模型不支持原生工具调用时回退到经过校验的 JSON 规划。
     */
    @Test void unsupportedNativeToolsFallBackToValidatedJson() {
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenThrow(new IllegalStateException("不支持"));
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenReturn(
                "```json\n{\"useKnowledge\":true,\"knowledgeQuery\":\"合同期限\",\"useMemory\":false}\n```");
        Map<?, ?> plan = (Map<?, ?>) new DplNode(planner).apply(new AgentState(input("合同什么时候结束"))).get("dpl");
        assertEquals("MODEL_JSON", plan.get("planningStatus"));
        assertEquals(true, plan.get("useKnowledge")); assertEquals(false, plan.get("useMemory"));
        assertEquals("合同期限", plan.get("query"));
    }

    /**
     * 验证格式无效或未授权的规划动作不会执行。
     */
    @Test void invalidOrUnauthorizedActionsNeverExecute() {
        when(plugins.forAccess(eq(7L), anyLong())).thenReturn(List.of(Map.of("toolId", "allowed", "name", "已授权工具", "description", "查询", "enabled", true)));
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", "{\"useKnowledge\":false,\"useMemory\":false,\"toolIds\":[\"not-allowed\"]}"))));
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenReturn(
                "{\"useKnowledge\":false,\"useMemory\":false,\"toolIds\":[\"not-allowed\"]}");
        Map<?, ?> plan = (Map<?, ?>) new DplNode(planner).apply(new AgentState(input("执行任务"))).get("dpl");
        assertEquals("FAILED", plan.get("planningStatus"));
        assertEquals(List.of(), plan.get("toolIds"));
        assertEquals(false, plan.get("useKnowledge")); assertEquals(false, plan.get("useMemory"));
        verify(plugins, never()).run(anyLong(), anyString(), anyString(), anyString(), anyString(), anyMap());
    }

    /**
     * 仅允许显式调用的技能不在自动目录中。模型重复用户的选择不应吞掉两项检索和工具候选。
     * 技能节点才有权核验显式请求，此处不把它升级为自动授权。
     */
    @Test void explicitEchoKeepsEvidenceAndToolPlan() {
        Map<String, Object> state = input("查茶园海拔和我的偏好");
        state.put("requestedSkillCode", "assembly-note");
        when(plugins.forAccess(eq(7L), anyLong())).thenReturn(List.of(
                Map.of("toolId", "lookup", "name", "核对目录", "description", "查询", "enabled", true)));
        String planJson = """
                {"useKnowledge":true,"knowledgeQuery":"茶园海拔","useMemory":true,"memoryQuery":"喜欢喝的茶",
                 "includeHistory":false,"skillCode":"assembly-note","toolIds":["lookup"]}
                """;
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", planJson))));
        Map<String, Object> plan = planner.plan(new AgentState(state));
        assertEquals("MODEL_TOOL", plan.get("planningStatus"));
        assertEquals("", plan.get("skillCode"));
        assertEquals("茶园海拔", plan.get("query"));
        assertEquals("喜欢喝的茶", plan.get("memoryQuery"));
        assertEquals(List.of("lookup"), plan.get("toolIds"));
        verify(models, never()).chat(anyString(), anyString(), anyString(), anyString());
    }

    /** 另一项自动技能即使已经授权，也不能替换本轮用户明确选择的技能。 */
    @Test void conflictingAutomaticSkillCannotReplaceExplicitSkill() {
        Map<String, Object> state = input("仅按指定技能执行");
        state.put("requestedSkillCode", "assembly-note");
        when(skills.planningDirectory(7L, 0L)).thenReturn(List.of(Map.of("code", "other", "name", "其他", "description", "其他技能")));
        String response = """
                {"useKnowledge":false,"useMemory":false,"skillCode":"other","toolIds":[]}
                """;
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", response))));
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenReturn(response);
        Map<String, Object> plan = planner.plan(new AgentState(state));
        assertEquals("FAILED", plan.get("planningStatus"));
        assertEquals("", plan.get("skillCode"));
        assertEquals(List.of(), plan.get("toolIds"));
    }

    /**
     * 验证结构化规划只能选择资源目录内的技能和外部工具。
     */
    @Test void structuredPlanSelectsOnlyCataloguedSkillAndTool() {
        when(skills.planningDirectory(7L, 0L)).thenReturn(List.of(Map.of("code", "summary", "name", "整理", "description", "整理资料")));
        when(plugins.forAccess(eq(7L), anyLong())).thenReturn(List.of(Map.of("toolId", "allowed", "name", "可用工具", "description", "查询", "enabled", true)));
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(
                call("submit_route_plan", "{\"useKnowledge\":false,\"useMemory\":false,\"skillCode\":\"summary\",\"toolIds\":[\"allowed\"]}"))));
        Map<?, ?> plan = (Map<?, ?>) new DplNode(planner).apply(new AgentState(input("整理资料"))).get("dpl");
        assertEquals("summary", plan.get("skillCode")); assertEquals(List.of("allowed"), plan.get("toolIds"));
        assertEquals("NEEDS_CONFIRMATION", plan.get("toolStatus"));
    }

    /**
     * 验证缺少资源权限的成员不会将对应资源暴露给规划器。
     */
    @Test void memberWithoutResourcePermissionsDoesNotExposeThemToPlanner() {
        ConsoleIdentity member = new ConsoleIdentity(3, 2, 2, "member", "TENANT_MEMBER", false, "", "");
        ConsoleContext.set(member); when(permissions.effective(member)).thenReturn(Set.of("tenant.graph.run"));
        Map<?, ?> plan = (Map<?, ?>) new DplNode(planner).apply(new AgentState(input("查询资料"))).get("dpl");
        assertEquals("NO_RESOURCES", plan.get("planningStatus"));
        assertEquals("UNAVAILABLE", plan.get("knowledgeStatus")); assertEquals("UNAVAILABLE", plan.get("memoryStatus"));
        verifyNoInteractions(models);
        verify(knowledgeMapper, never()).selectById(anyLong());
        verify(memory, never()).mounts(anyLong());
    }

    /**
     * 验证工具确认范围仅覆盖用户先前看到并确认的工具标识。
     */
    @Test void confirmationOnlyCoversThePreviouslyDisplayedToolIds() {
        SemanticRoutePlanner stub = mock(SemanticRoutePlanner.class);
        when(stub.plan(any())).thenReturn(Map.of("useKnowledge", false, "useMemory", false,
                "planningStatus", "MODEL_TOOL", "toolIds", List.of("one", "two")));
        Map<String, Object> state = input("执行外部任务");
        state.put("skillToolsConfirmed", true); state.put("confirmToolScopeProvided", true);
        state.put("confirmedToolIds", List.of("one"));
        Map<?, ?> plan = (Map<?, ?>) new DplNode(stub).apply(new AgentState(state)).get("dpl");
        assertEquals("NEEDS_CONFIRMATION", plan.get("toolStatus"));
        assertEquals(false, plan.get("toolsConfirmed"));
    }
}
