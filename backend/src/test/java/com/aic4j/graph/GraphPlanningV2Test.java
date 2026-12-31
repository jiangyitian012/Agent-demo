package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Document;
import com.aic4j.entity.Knowledge;
import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.mapper.DocumentMapper;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.model.ModelCallContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.AgentPluginService;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.ModelService;
import com.aic4j.service.PermissionService;
import com.aic4j.service.RagGrantService;
import com.aic4j.service.SkillRuntimeService;
import com.aic4j.service.impl.knowledge.KnowledgeManagementServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.bsc.langgraph4j.state.AgentState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.transaction.PlatformTransactionManager;

/** 用独立模拟数据验证新图联合规划、资源调度与检查点重入，不连接外部模型或数据库。 */
class GraphPlanningV2Test {
    private final ModelService models = mock(ModelService.class);
    private final KnowledgeMapper catalogs = mock(KnowledgeMapper.class);
    private final MemoryManagementService memory = mock(MemoryManagementService.class);
    private final KnowledgeManagementService knowledge = mock(KnowledgeManagementService.class);
    private final RagGrantService grants = mock(RagGrantService.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final SemanticRoutePlanner planner = new SemanticRoutePlanner(models, catalogs, memory,
            mock(AgentPluginService.class), mock(SkillRuntimeService.class), permissions, json);
    private final ContextNode context = new ContextNode(knowledge, memory, json, null, grants, permissions);
    private final Map<String, Object> state = new LinkedHashMap<>();

    /** 设定新图的固定身份、轮次和可见目录；每个测试独立构造对象。 */
    @BeforeEach void prepare() {
        TenantContext.set(51L);
        Knowledge item = new Knowledge();
        item.id = 18L;
        item.name = "测试资料";
        when(catalogs.selectById(18L)).thenReturn(item);
        when(grants.allowed(44L, 18L, false)).thenReturn(Set.of(101L, 202L));
        state.put("graphVersion", "v2");
        state.put("agentId", 5L);
        state.put("skillAccessKeyId", 44L);
        state.put("knowledgeId", 18L);
        state.put("memoryLibraryId", 21L);
        state.put("turnId", "turn-001");
        state.put("userKey", "subject-003");
        state.put("provider", "DEEPSEEK");
        state.put("model", "mock");
        state.put("message", "结合我的开发背景讲解 Agent");
        state.put("memoryEntities", Map.of("customer", "subject-003"));
    }

    /** 主线程与任务池分别清理，不把模拟身份带进下一组测试。 */
    @AfterEach void cleanup() {
        context.close();
        TenantContext.clear();
        ConsoleContext.clear();
    }

    /**
     * NLU 与 DPL 只触发一个请求，且旧意图不进入本轮规划。重复进入 DST 不重复追加输入。
     * @throws Exception 序列化或节点执行出错时由测试框架报告
     */
    @Test void sharedPlanAndRepeatedDst() throws Exception {
        state.put("nlu", Map.of("summary", "上轮意图不可继承"));
        state.put("history", List.of(Map.of("role", "assistant", "content", "最近一次回答")));
        String args = """
            {"intent":"EXPLAIN","summary":"讲解 Agent","sentiment":"NEUTRAL","entities":{"topic":"Agent"},
            "useKnowledge":true,"knowledgeQuery":"Agent","useMemory":true,"memoryQuery":"开发背景",
            "dependency":"INDEPENDENT","includeHistory":false,"skillCode":"","toolIds":[]}
            """;
        when(models.toolPlan(anyString(), anyString(), anyList(), anyList())).thenAnswer(
                new Answer<Map<String, Object>>() {
                    /** 记录一次模型请求并返回一份同时包含理解和路由的数据。 */
                    public Map<String, Object> answer(InvocationOnMock invocation) {
                        ModelCallContext.markRequest("DEEPSEEK");
                        return Map.of("tool_calls", List.of(Map.of("function",
                                Map.of("name", "submit_route_plan", "arguments", args))));
                    }
                });
        try (ModelCallContext ignored = ModelCallContext.open(null, null, null, false)) {
            state.putAll(new NluNode(models, json, planner).apply(new AgentState(state)));
            state.putAll(new DstNode().apply(new AgentState(state)));
            state.putAll(new DstNode().apply(new AgentState(state)));
            state.putAll(new DplNode(planner).apply(new AgentState(state)));
            assertEquals(1, state.get("turn"));
            assertEquals(2, ((List<?>) state.get("history")).size());
            assertEquals("CONTEXT", state.get("route"));
            assertEquals(1, ModelCallContext.nodeRequests().size());
            for (String node : List.of("nlu", "dpl"))
                assertEquals(ModelCallContext.nodeRequests().get(0), ((Map<?, ?>) state.get(node)).get("planningRequestId"));
        }
        @SuppressWarnings("unchecked") ArgumentCaptor<List<Map<String, Object>>> input = ArgumentCaptor.forClass((Class) List.class);
        verify(models, times(1)).toolPlan(anyString(), anyString(), input.capture(), anyList());
        verifyNoMoreInteractions(models);
        assertFalse(input.getValue().toString().contains("上轮意图不可继承"));
        assertFalse(input.getValue().toString().contains("subject-003"));
    }

    /**
     * 验证单独问候不进入模型规划，图片附件或附加任务必须走正常规划。
     * @throws Exception 节点调用失败时报告
     */
    @Test void greetingSkipsPlanningOnlyWhenIndependent() throws Exception {
        NluNode nlu = new NluNode(models, json, planner);
        state.put("message", "你好！");
        assertEquals(true, nlu.apply(new AgentState(state)).get("fastPath"));
        verifyNoInteractions(models);
        try (ModelCallContext active = ModelCallContext.open(null, null, null, false)) {
            active.setAttachments(List.of(), List.of("picture"));
            assertEquals(false, nlu.apply(new AgentState(state)).get("fastPath"));
        }
        state.put("message", "你好，帮我查资料");
        assertEquals(false, nlu.apply(new AgentState(state)).get("fastPath"));
        verify(models, times(2)).toolPlan(anyString(), anyString(), anyList(), anyList());
    }

    /** 即使模型提出双库查询，明确的上一轮复述仍只看原话。无历史和混合任务必须保留原有路线。 */
    @Test void preferenceRestatementUsesOnlyTheLastUserTurn() {
        state.put("proposal", Map.of("useKnowledge", true, "useMemory", true, "toolIds", List.of()));
        DplNode dpl = new DplNode(planner);
        String statement = "我偏爱清淡的食物。";
        state.put("message", statement);
        assertEquals("DIRECT", dpl.apply(new AgentState(state)).get("route"));
        String question = "我刚才说自己偏爱什么食物？";
        state.put("message", question);
        state.put("history", List.of(Map.of("role", "user", "content", statement),
                Map.of("role", "assistant", "content", "明白了"), Map.of("role", "user", "content", question)));
        assertEquals("DIRECT", dpl.apply(new AgentState(state)).get("route"));
        state.put("history", List.of(Map.of("role", "user", "content", question)));
        assertEquals("CONTEXT", dpl.apply(new AgentState(state)).get("route"));
        state.put("message", "我喜欢酸味，结合以前的偏好推荐两道菜。");
        assertEquals("CONTEXT", dpl.apply(new AgentState(state)).get("route"));
        state.put("message", "我喜欢什么口味");
        assertEquals("CONTEXT", dpl.apply(new AgentState(state)).get("route"));
    }

    /** 调试暂停期间撤销读取权限后，无论旧候选如何选择，都不能重新放开。 */
    @Test void revokedMemberAccessBlocksCandidate() {
        ConsoleIdentity actor = new ConsoleIdentity(20L, 51L, 51L, "test", "MEMBER", false, "", "");
        ConsoleContext.set(actor);
        when(permissions.effective(actor)).thenReturn(Set.of("tenant.graph.run"));
        state.put("proposal", Map.of("useKnowledge", true, "useMemory", true, "toolIds", List.of()));
        Map<String, Object> update = new DplNode(planner).apply(new AgentState(state));
        assertEquals("DIRECT", update.get("route"));
        Map<?, ?> plan = (Map<?, ?>) update.get("dpl");
        assertEquals("UNAVAILABLE", plan.get("knowledgeStatus"));
        assertEquals("UNAVAILABLE", plan.get("memoryStatus"));
        verifyNoInteractions(models);
    }

    /**
     * 屏障必须等到两个分支都开始才放行，从而验证并发并检查租户、标签、实体与用量隔离。
     * @throws Exception 并发任务未能按时到达屏障时报告
     */
    @Test void independentReadsOverlapAndCarryTheSameScope() throws Exception {
        state.put("dpl", Map.of("useKnowledge", true, "useMemory", true, "query", "Agent", "memoryQuery", "开发背景"));
        CyclicBarrier bothStarted = new CyclicBarrier(2);
        when(knowledge.recall(any())).thenAnswer(new Answer<Map<String, Object>>() {
            /** 知识分支只能读取标签和授权版本，不能继承实时输出流。 */
            public Map<String, Object> answer(InvocationOnMock invocation) throws Exception {
                bothStarted.await(4, TimeUnit.SECONDS);
                assertEquals(51L, TenantContext.require());
                assertFalse(ModelCallContext.streaming());
                assertEquals(List.of(List.of("公开")), ModelCallContext.knowledgeTagGroups(18L));
                JsonNode query = invocation.getArgument(0);
                assertEquals("公开", query.at("/tagGroups/0/0").asText());
                assertEquals(2, query.path("permittedVersions").size());
                ModelCallContext.record("audit", json.createObjectNode().put("prompt_tokens", 2).put("completion_tokens", 1));
                return Map.of("resultStatus", "HIT", "hits", List.of(Map.of("versionId", 101L)));
            }
        });
        when(memory.recallForDebug(eq(5L), eq("subject-003"), eq(Map.of("customer", "subject-003")),
                eq("开发背景"), eq(false))).thenAnswer(new Answer<Map<String, Object>>() {
            /** 记忆分支只按授权实体读取，不继承知识标签与附件。 */
            public Map<String, Object> answer(InvocationOnMock invocation) throws Exception {
                bothStarted.await(4, TimeUnit.SECONDS);
                assertEquals(51L, TenantContext.require());
                assertNull(ModelCallContext.knowledgeTagGroups(18L));
                assertFalse(ModelCallContext.hasAttachments());
                return Map.of("memories", List.of("用户使用 Java"));
            }
        });
        try (ModelCallContext active = ModelCallContext.open(null, null, null, false)) {
            active.setKnowledgeTagGroups(Map.of(18L, List.of(List.of("公开"))));
            active.setAttachments(List.of("附件"), List.of());
            state.putAll(context.apply(new AgentState(state)));
            Map<?, ?> result = (Map<?, ?>) state.get("retrieval");
            assertEquals("PARALLEL", result.get("executionMode"));
            assertEquals("HIT", result.get("knowledgeStatus"));
            assertEquals("READ", result.get("memoryStatus"));
            assertEquals(2, ((List<?>) result.get("branches")).size());
            assertEquals(2L, json.valueToTree(active.usage()).at("/models/0/input_tokens").asLong());
            assertTrue(ModelCallContext.hasAttachments());
        }
    }

    /** 在真实服务商的计划形状上模拟误判，DPL 需要修正依赖关系并保留原始候选供审计。 */
    @Test void localDecisionOverridesAnIndependentChapterPlan() {
        independentChapterPlan();
        state.putAll(new DplNode(planner).apply(new AgentState(state)));
        Map<?, ?> plan = (Map<?, ?>) state.get("dpl");
        assertEquals("INDEPENDENT", ((Map<?, ?>) state.get("proposal")).get("dependency"));
        assertEquals("MEMORY_FIRST", plan.get("dependency"));
        assertEquals("第三章", plan.get("query"));
        assertEquals(true, plan.get("useMemory"));
        when(memory.recallForDebug(eq(5L), eq("subject-003"), anyMap(), anyString(), eq(false)))
                .thenReturn(Map.of("memories", List.of()));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals("CLARIFY", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
        verify(memory).recallForDebug(eq(5L), eq("subject-003"), anyMap(), eq("我上次提到的书名或文档名"), eq(false));
        verifyNoInteractions(knowledge);
    }

    /** 用户历史中唯一的明确书名可以代替记忆定位。助手生成的其他标题不能影响授权版本范围。 */
    @Test void onlyAnExplicitUserTitleCanBindThePublishedVersion() {
        independentChapterPlan();
        state.put("history", List.of(Map.of("role", "user", "content", "我最近在读《测试手册》"),
                Map.of("role", "assistant", "content", "也许你想读《其他书》")));
        state.putAll(new DplNode(planner).apply(new AgentState(state)));
        when(knowledge.resolveMentionedDocument(18L, List.of("《测试手册》"), Set.of(101L, 202L), List.of()))
                .thenReturn(Map.of("status", "RESOLVED", "versionId", 101L));
        when(knowledge.recall(any())).thenReturn(Map.of("resultStatus", "HIT", "hits", List.of(Map.of("versionId", 101L))));
        state.putAll(context.apply(new AgentState(state)));
        ArgumentCaptor<JsonNode> query = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge).recall(query.capture());
        assertEquals("[101]", query.getValue().path("permittedVersions").toString());
        assertEquals("第三章", query.getValue().path("queryText").asText());
        verifyNoInteractions(memory);
    }

    /** 近期原话有多个书名时必须请用户指定目标，不可对两份资料执行宽范围搜索。 */
    @Test void multipleTitlesStopBeforeAnyDocumentLookup() {
        independentChapterPlan();
        state.put("history", List.of(Map.of("role", "user", "content", "我最近读过《甲》《乙》")));
        state.putAll(new DplNode(planner).apply(new AgentState(state)));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals("AMBIGUOUS", ((Map<?, ?>) state.get("retrieval")).get("documentResolution"));
        assertEquals("CLARIFY", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
        verifyNoInteractions(memory, knowledge);
    }

    /** 生成一个把“上次提到的书”误判成独立知识检索的模型候选。 */
    private void independentChapterPlan() {
        state.put("message", "上次我提到的那本书，第三章讲了什么？");
        state.put("proposal", Map.of("planningStatus", "MODEL_TOOL", "dependency", "INDEPENDENT",
                "useKnowledge", true, "useMemory", false, "query", "猜测书名 第三章",
                "knowledgeStatus", "NOT_REQUIRED", "memoryStatus", "NOT_REQUIRED"));
    }

    /** 只查知识时，即使模型首次改写没有命中，也不能把含身份信息的完整原话交给向量和重排服务。 */
    @Test void knowledgeOnlyRetryNeverForwardsAPersonalStatement() {
        state.put("message", "我现在在甲公司任职，按资料讲 RAG");
        state.put("dpl", Map.of("useKnowledge", true, "query", "检索增强生成"));
        when(knowledge.recall(any())).thenReturn(Map.of("resultStatus", "NO_HIT", "hits", List.of()));
        state.putAll(context.apply(new AgentState(state)));
        ObservationNode observe = new ObservationNode();
        assertEquals("CONTINUE", observe.apply(new AgentState(state)).get("observeRoute"));
        state.put("nlu", Map.of("entities", Map.of("topic", "RAG", "company", "甲公司")));
        state.putAll(observe.apply(new AgentState(state)));
        assertEquals("RETRY", state.get("observeRoute"));
        state.putAll(context.apply(new AgentState(state)));
        ArgumentCaptor<JsonNode> requests = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge, times(2)).recall(requests.capture());
        assertEquals("RAG", requests.getValue().path("queryText").asText());
        for (JsonNode request : requests.getAllValues()) assertFalse(request.toString().contains("甲公司"));
    }

    /** 同轮给出条件时，只把独立的资料主题交给知识检索，不能直接转发个人条件。 */
    @Test void currentPreferenceOnlyUsesPublicTopicForRetrieval() {
        state.put("message", "我偏好简短解释，推荐一本教材");
        state.put("nlu", Map.of("entities", Map.of("preference", "简短解释", "topic", "教材")));
        AgentState turn = new AgentState(state);
        // 首选规划器已经分离好的主题，含偏好值的改写只能使用用户明示的公共主题。
        assertEquals("入门教材目录", DplNode.knowledgeQuery(turn, "入门教材目录", true));
        assertEquals("教材", DplNode.knowledgeQuery(turn, "简短解释 教材", true));
        assertEquals("教材", DplNode.knowledgeQuery(turn, state.get("message"), true));
        state.put("nlu", Map.of("entities", Map.of("偏好", "简短解释")));
        assertEquals("教材目录", DplNode.knowledgeQuery(new AgentState(state), "简短解释 教材目录", true));
        assertEquals("", DplNode.knowledgeQuery(new AgentState(state), "简短解释", true));
        assertEquals("", DplNode.knowledgeQuery(new AgentState(state), "我喜欢简短解释 教材", true));
        state.put("nlu", Map.of("entities", Map.of("偏好", "简短解释", "姓名", "张三")));
        assertEquals("", DplNode.knowledgeQuery(new AgentState(state), "张三 简短解释 教材", true));
    }

    /** 技能强制知识查询也必须遵守隐私边界。无法拆分独立主题时不发送原话或敏感实体。 */
    @Test void requiredSkillCannotSendPrivateProfileAsKnowledgeQuery() {
        SkillRuntimeService skills = mock(SkillRuntimeService.class);
        when(skills.select(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Map.of("runId", 77L, "code", "summary", "knowledgeMode", "REQUIRE", "memoryMode", "OFF"));
        state.put("message", "我叫张三，帮我查资料");
        state.put("nlu", Map.of("entities", Map.of("姓名", "张三", "topic", "张三")));
        state.put("dpl", Map.of("useKnowledge", false, "useMemory", false));
        state.put("requestedSkillCode", "summary");
        state.putAll(new SkillNode(skills, permissions).apply(new AgentState(state)));
        assertEquals("", ((Map<?, ?>) state.get("dpl")).get("query"));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals(true, ((Map<?, ?>) state.get("retrieval")).get("queryRestricted"));
        assertEquals("CLARIFY", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
        verifyNoInteractions(knowledge, memory);
    }

    /** 依赖书名时只允许用户记忆命中的唯一发布版本，不能把记忆原文发送到向量检索端。 */
    @Test void dependentQueryRestrictsVersion() {
        state.put("dpl", Map.of("useKnowledge", true, "useMemory", true, "query", "第三章",
                "memoryQuery", "上次提到的书名", "dependency", "MEMORY_FIRST"));
        List<String> personal = List.of("用户私有偏好，最近看《Agent 手册》");
        when(memory.recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean()))
                .thenReturn(Map.of("memories", personal));
        when(knowledge.resolveMentionedDocument(18L, personal, Set.of(101L, 202L), List.of()))
                .thenReturn(Map.of("status", "RESOLVED", "versionId", 101L));
        when(knowledge.recall(any())).thenReturn(Map.of("resultStatus", "HIT", "hits", List.of(Map.of("versionId", 101L))));
        state.putAll(context.apply(new AgentState(state)));
        ArgumentCaptor<JsonNode> query = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge).recall(query.capture());
        assertEquals("[101]", query.getValue().path("permittedVersions").toString());
        assertFalse(query.getValue().toString().contains("私有偏好"));
        assertEquals("CONTINUE", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
    }

    /** 多个匹配书名需要澄清，禁止调用全库召回。 */
    @Test void ambiguousDocumentStopsBeforeRecall() {
        state.put("dpl", Map.of("useKnowledge", true, "useMemory", true, "dependency", "MEMORY_FIRST"));
        when(memory.recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean()))
                .thenReturn(Map.of("memories", List.of("《甲》《乙》")));
        when(knowledge.resolveMentionedDocument(anyLong(), anyList(), anySet(), anyList()))
                .thenReturn(Map.of("status", "AMBIGUOUS"));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals("CLARIFY", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
        verify(knowledge, never()).recall(any());
    }

    /**
     * 演示模式缺少记忆库时仍要停下来追问书名，不能把第三章当成独立知识检索条件。
     * @throws Exception 联合规划异常时由测试框架报告
     */
    @Test void demoMissingBookReferenceNeverWidensSearch() throws Exception {
        state.put("provider", "DEMO");
        state.remove("memoryLibraryId");
        state.put("message", "上次我提到的那本书，第三章讲了什么？");
        state.putAll(new NluNode(models, json, planner).apply(new AgentState(state)));
        state.putAll(new DplNode(planner).apply(new AgentState(state)));
        assertEquals("CONTEXT", state.get("route"));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals("CLARIFY", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
        verifyNoInteractions(memory, knowledge, models);
    }

    /** 实体字段缺失时改写召回问题没有意义，观察节点应要求补充接入配置。 */
    @Test void absentSubjectCannotBeReplacedByAKeywordRetry() {
        state.put("dpl", Map.of("useMemory", true, "memoryQuery", "常用语言"));
        when(memory.recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean()))
                .thenReturn(Map.of("memories", List.of(), "libraries", List.of(Map.of("status", "MISSING_ENTITY_ID"))));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals("MISSING_ENTITY_ID", ((Map<?, ?>) state.get("retrieval")).get("memoryStatus"));
        assertEquals("CLARIFY", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
    }

    /** 查询仅少了句末标点时不应重新向外部模型计费。 */
    @Test void punctuationAloneDoesNotTriggerRetry() {
        state.put("message", "我喜欢什么茶？");
        state.put("dpl", Map.of("useMemory", true, "memoryQuery", "我喜欢什么茶"));
        when(memory.recallForDebug(anyLong(), anyString(), anyMap(), anyString(), anyBoolean()))
                .thenReturn(Map.of("memories", List.of()));
        state.putAll(context.apply(new AgentState(state)));
        assertEquals("CONTINUE", new ObservationNode().apply(new AgentState(state)).get("observeRoute"));
    }

    /**
     * 在真实的文档定位函数上核对发布指针、第三方版本授权、标签和多译本歧义。
     * Mapper 返回人工构造的两条记录，无需创建真实文档或保存个人记忆。
     */
    @Test void versionAndTagRestrictionsApplyBeforeTitleResolution() {
        DocumentMapper documents = mock(DocumentMapper.class);
        KnowledgeDocumentMetaMapper metas = mock(KnowledgeDocumentMetaMapper.class);
        KnowledgeVersionMapper versions = mock(KnowledgeVersionMapper.class);
        KnowledgeManagementServiceImpl locator = new KnowledgeManagementServiceImpl(catalogs, null,
                documents, metas, versions, null, null, null, null, null, null, null, json, null, null,
                null, mock(PlatformTransactionManager.class));
        Document book = new Document();
        book.id = 31L;
        book.name = "AI-Agents-in-Depth-zh-CN.pdf";
        KnowledgeVersion published = new KnowledgeVersion();
        published.id = 101L;
        published.documentId = book.id;
        KnowledgeDocumentMeta meta = new KnowledgeDocumentMeta();
        meta.currentVersionId = published.id;
        meta.tagsJson = "[\"公开\"]";
        when(metas.selectById(book.id)).thenReturn(meta);
        Document another = new Document();
        another.id = 32L;
        another.name = "AI-Agents-in-Depth-en-US.pdf";
        KnowledgeVersion translated = new KnowledgeVersion();
        translated.id = 202L;
        translated.documentId = another.id;
        KnowledgeDocumentMeta otherMeta = new KnowledgeDocumentMeta();
        otherMeta.currentVersionId = translated.id;
        otherMeta.tagsJson = "[\"内部\"]";
        when(metas.selectById(another.id)).thenReturn(otherMeta);
        when(documents.selectList(any())).thenReturn(List.of(book, another));
        when(versions.selectList(any())).thenReturn(List.of(published, translated));
        List<String> clue = List.of("上次读了《AI Agents in Depth》");
        assertEquals("AMBIGUOUS", locator.resolveMentionedDocument(18L, clue, null, List.of()).get("status"));
        assertEquals(101L, locator.resolveMentionedDocument(18L, clue, null, List.of(List.of("公开"))).get("versionId"));
        assertEquals(202L, locator.resolveMentionedDocument(18L, clue, Set.of(202L), List.of()).get("versionId"));
        assertEquals("MISSING", locator.resolveMentionedDocument(18L, clue, Set.of(101L), List.of(List.of("内部"))).get("status"));
        meta.currentVersionId = 303L;
        assertEquals("MISSING", locator.resolveMentionedDocument(18L, clue, Set.of(101L), List.of()).get("status"));
        assertEquals("UNAVAILABLE", locator.resolveMentionedDocument(18L, clue, Set.of(), List.of()).get("status"));
    }

    /** 首次未命中后只允许一次原话重试，两个阶段都查不到也不形成无限回边。 */
    @Test void retryIsBoundedAndNeverReplaysOtherNodes() {
        state.put("message", "原始问题");
        state.put("dpl", Map.of("useKnowledge", true, "query", "已改写问题"));
        when(knowledge.recall(any())).thenReturn(Map.of("resultStatus", "NO_HIT", "hits", List.of()));
        ObservationNode observe = new ObservationNode();
        state.putAll(context.apply(new AgentState(state)));
        state.putAll(observe.apply(new AgentState(state)));
        assertEquals("RETRY", state.get("observeRoute"));
        state.putAll(context.apply(new AgentState(state)));
        state.putAll(observe.apply(new AgentState(state)));
        assertEquals("CONTINUE", state.get("observeRoute"));
        assertEquals(1, ((Map<?, ?>) state.get("observation")).get("retryCount"));
        ArgumentCaptor<JsonNode> queries = ArgumentCaptor.forClass(JsonNode.class);
        verify(knowledge, times(2)).recall(queries.capture());
        assertEquals("原始问题", queries.getValue().path("queryText").asText());
        verifyNoInteractions(memory, models);
    }
}
