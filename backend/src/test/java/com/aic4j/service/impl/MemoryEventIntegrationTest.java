package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryTask;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.entity.RetrievalModel;
import com.aic4j.controller.open.OpenChatController;
import com.aic4j.controller.open.OpenMemoryController;
import com.aic4j.service.UserTokenService;
import com.aic4j.service.SkillService;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryTaskMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.mapper.KnowledgeSettingsMapper;
import com.aic4j.service.AccessKeyService;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.service.RetrievalModelService;
import com.aic4j.service.AgentOptionsService;
import com.aic4j.service.GraphService;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.KnowledgeUploadPreviewService;
import com.aic4j.service.MemoryAccessDeniedException;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.MemoryExternalService;
import com.aic4j.service.ModelService;
import com.aic4j.security.TenantContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.scheduling.TaskScheduler;

/** 仅允许使用随机命名的隔离库，验证图、任务、事件和实体隔离的真实数据库交互。 */
@EnabledIfEnvironmentVariable(
        named = "AIC4J_IT_DB",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
            "spring.datasource.url=${AIC4J_IT_DB}",
            "app.security.master-key-file=${AIC4J_IT_KEY}"
        })
class MemoryEventIntegrationTest {
    @Autowired private MemoryManagementServiceImpl memory;
    @Autowired private GraphService graph;
    @Autowired private AgentMapper agents;
    @Autowired private MemoryTaskMapper tasks;
    @Autowired private ObjectMapper json;
    @Autowired private KnowledgeManagementService knowledge;
    @Autowired private KnowledgeUploadPreviewService previews;
    @Autowired private AgentOptionsService agentOptions;
    @Autowired private MemoryExternalService externalMemory;
    @Autowired private OpenChatController openChat;
    @Autowired private OpenMemoryController openMemory;
    @Autowired private UserTokenService userTokens;
    @Autowired private SkillService skills;
    @Autowired private AccessKeyService accessKeys;
    @Autowired private ExternalSubjectService externalSubjects;
    @Autowired private KnowledgeManagementServiceImpl knowledgeImpl;
    @Autowired private KnowledgeVersionMapper knowledgeVersions;
    @Autowired private KnowledgeSettingsMapper knowledgeSettings;
    @MockBean private ModelService models;
    @MockBean private RetrievalModelService retrieval;
    @MockBean private TaskScheduler scheduler;
    private long libraryId;
    private long agentId;
    private long ruleId;
    private final List<String[]> sessions = new ArrayList<String[]>();
    private final Answers answers = new Answers();

    @BeforeEach
    void setup() {
        TenantContext.set(1);
        reset(models);
        reset(retrieval);
        answers.failuresRemaining = 0;
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenAnswer(answers);
        Agent agent = new Agent();
        agent.name = "隔离测试智能体";
        agent.provider = "DEMO";
        agent.model = "local-demo";
        agents.insert(agent);
        agentId = agent.id;
        ObjectNode library = json.createObjectNode();
        library.put("name", "隔离测试记忆库");
        library.put("description", "自动测试");
        libraryId =
                Long.parseLong(String.valueOf(memory.saveLibrary(null, library).get("libraryId")));
        ObjectNode rule = json.createObjectNode();
        rule.put("name", "事实与事件");
        rule.put("type", "FACT");
        rule.put("autoUpdate", true);
        rule.putArray("fields");
        ruleId =
                Long.parseLong(
                        String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode();
        mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "userId");
        mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
    }

    @AfterEach
    void cleanupCheckpoints() {
        try {
            for (String[] item : sessions) graph.clearHistory(agentId, item[0], item[1]);
            sessions.clear();
            tasks.delete(new QueryWrapper<MemoryTask>().eq("library_id", libraryId));
        } finally { TenantContext.clear(); ConsoleContext.clear(); }
    }

    @Test
    void externalClientsAreIsolatedAndRotationKeepsTheirNamespace() {
        Map<String, Object> firstKey = accessKeys.create("接入方甲", agentId);
        Map<String, Object> secondKey = accessKeys.create("接入方乙", agentId);
        final String firstCredential = "Bearer " + firstKey.get("token");
        String secondCredential = "Bearer " + secondKey.get("token");
        String first = "Bearer " + userTokens.issue(firstCredential, agentId, "相同用户", 900).get("accessToken");
        String second = "Bearer " + userTokens.issue(secondCredential, agentId, "相同用户", 900).get("accessToken");
        ObjectNode input = json.createObjectNode(); input.put("entityId", "相同用户"); input.put("ruleId", ruleId);
        input.put("type", "FACT"); input.put("content", "我喜欢茉莉花茶");
        openMemory.add(agentId, libraryId, first, "same-request", input);
        ObjectNode subject = json.createObjectNode(); subject.put("entityId", "相同用户");
        assertEquals(1, ((List<?>) openMemory.search(agentId, libraryId, first, subject).get("items")).size());
        assertEquals(0, ((List<?>) openMemory.search(agentId, libraryId, second, subject).get("items")).size());
        Agent otherAgent = new Agent(); otherAgent.name = "同一接入方的另一个智能体";
        otherAgent.provider = "DEMO"; otherAgent.model = "local-demo"; agents.insert(otherAgent);
        ObjectNode sharedMount = json.createObjectNode(); sharedMount.put("accessMode", "READ_WRITE");
        sharedMount.put("entityIdField", "userId"); sharedMount.putArray("ruleIds").add(ruleId);
        memory.saveMount(otherAgent.id, libraryId, sharedMount);
        Map<String, Object> sharedKey = accessKeys.create("同一接入方另一凭据", otherAgent.id, ((Number) firstKey.get("id")).longValue());
        String shared = "Bearer " + userTokens.issue("Bearer " + sharedKey.get("token"), otherAgent.id, "相同用户", 900).get("accessToken");
        assertEquals(1, ((List<?>) openMemory.search(otherAgent.id, libraryId, shared, subject).get("items")).size());
        String session = UUID.randomUUID().toString();
        String firstInternal = externalSubjects.scoped(((Number) firstKey.get("id")).longValue(), "相同用户");
        String secondInternal = externalSubjects.scoped(((Number) secondKey.get("id")).longValue(), "相同用户");
        sessions.add(new String[] {firstInternal, session}); sessions.add(new String[] {secondInternal, session});
        OpenChatController.ChatRequest request = new OpenChatController.ChatRequest(agentId, null, "相同用户", session, "我喜欢什么茶？", Map.of());
        Map<String, Object> firstChat = openChat.chat(first, request);
        Map<String, Object> secondChat = openChat.chat(second, request);
        assertTrue(String.valueOf(firstChat.get("memories")).contains("茉莉花茶"));
        assertTrue(((List<?>) secondChat.get("memories")).isEmpty());
        Map<?, ?> write = (Map<?, ?>) firstChat.get("memoryWrite");
        Map<?, ?> task = (Map<?, ?>) ((List<?>) write.get("tasks")).get(0);
        long taskId = ((Number) task.get("taskId")).longValue();
        assertEquals("PENDING", openMemory.task(agentId, libraryId, taskId, first, subject).get("status"));
        assertThrows(MemoryAccessDeniedException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { openMemory.task(agentId, libraryId, taskId, second, subject); }
        });
        Map<String, Object> rotated = accessKeys.rotate(((Number) firstKey.get("id")).longValue());
        String replacementCredential = "Bearer " + rotated.get("token");
        String replacement = "Bearer " + userTokens.issue(replacementCredential, agentId, "相同用户", 900).get("accessToken");
        assertThrows(SecurityException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { accessKeys.authenticate(firstCredential, agentId); }
        });
        assertEquals(1, ((List<?>) openMemory.search(agentId, libraryId, replacement, subject).get("items")).size());
        assertEquals("PENDING", openMemory.task(agentId, libraryId, taskId, replacement, subject).get("status"));
        assertEquals(1L, ((Number) memory.subjects(libraryId, "相同用户", 1, 20).get("total")).longValue());
    }

    @Test
    void switchingCustomEntityRequiresNewSession() {
        ObjectNode mount = json.createObjectNode(); mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "customerId"); mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
        String session = session("操作员");
        graph.chat(agentId, "操作员", session, "我喜欢绿茶", Map.of("customerId", "客户甲"));
        assertThrows(MemoryConflictException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { graph.chat(agentId, "操作员", session, "继续", Map.of("customerId", "客户乙")); }
        });
        String other = session("操作员");
        Map<String, Object> result = graph.chat(agentId, "操作员", other, "继续", Map.of("customerId", "客户乙"));
        assertTrue(((List<?>) result.get("memories")).isEmpty());
    }

    @Test
    void unchangedEffectiveEntityCanOmitOptionalAlias() {
        String session = session("甲");
        graph.chat(agentId, "甲", session, "第一轮", Map.of("userId", "甲"));
        Map<String, Object> result = graph.chat(agentId, "甲", session, "第二轮", Map.of());
        assertEquals(2, ((Map<?, ?>) result.get("dst")).get("turn"));
    }

    @Test
    void customEntityCanResolveRecentEventWhenSessionHasOneSubject() {
        ObjectNode mount = json.createObjectNode(); mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "customerId"); mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
        String session = session("操作员"); Map<String, String> entity = Map.of("customerId", "客户甲");
        graph.chat(agentId, "操作员", session, "我计划下周三去杭州出差", entity);
        for (int i = 0; i < 8; i++) memory.processTasks();
        graph.chat(agentId, "操作员", session, "我计划下周四去北京出差", entity);
        for (int i = 0; i < 8; i++) memory.processTasks();
        graph.chat(agentId, "操作员", session, "那趟改到下周五", entity);
        for (int i = 0; i < 8; i++) memory.processTasks();
        List<Map<String, Object>> rows = entries("客户甲");
        assertEquals(2, rows.size());
        long beijing = idWith(rows, "content", "北京");
        assertEquals("下周五", valueFor(rows, beijing, "eventTime"));
    }

    @Test
    void consoleConversationCannotWriteMemoryWithoutPermission() {
        String sessionId = session("只读用户");
        ConsoleContext.set(new ConsoleIdentity(-1, 1, 1, "readonly", "TENANT_MEMBER", false, "", ""));
        Map<String, Object> result = graph.chat(agentId, "只读用户", sessionId, "我喜欢茉莉花茶", Map.of());
        Map<?, ?> write = (Map<?, ?>) result.get("memoryWrite");
        assertEquals("NO_PERMISSION", write.get("status"));
        assertEquals(0L, tasks.selectCount(new QueryWrapper<MemoryTask>().eq("library_id", libraryId)));
    }

    @Test
    void unrelatedMemoryIsNotPassedIntoTheGraph() {
        ObjectNode input = json.createObjectNode(); input.put("entityId", "甲"); input.put("ruleId", ruleId);
        input.put("type", "FACT"); input.put("content", "我喜欢茉莉花茶");
        externalMemory.add(agentId, libraryId, "memory-relevance", input, false);
        assertTrue(memory.recall(agentId, "甲", Map.of(), "今天的天气如何").isEmpty());
        assertTrue(memory.recall(agentId, "甲", Map.of(), "我喜欢什么茶").toString().contains("茉莉花茶"));
    }

    @Test
    void historicalProfileRequiresExplicitHistoryQuestionAndRemainsIsolated() {
        ObjectNode rule = json.createObjectNode();
        rule.put("name", "讲解偏好"); rule.put("type", "PROFILE"); rule.put("autoUpdate", true);
        ObjectNode field = rule.putArray("fields").addObject();
        field.put("code", "language"); field.put("name", "讲解语言"); field.put("cardinality", "SINGLE");
        long profile = Long.parseLong(String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode(); mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "userId"); mount.putArray("ruleIds").add(profile);
        memory.saveMount(agentId, libraryId, mount);
        ObjectNode value = json.createObjectNode(); value.put("entityId", "甲"); value.put("ruleId", profile);
        value.put("type", "PROFILE"); value.put("fieldCode", "language"); value.put("content", "我喜欢中文讲解");
        assertEquals(1, externalMemory.add(agentId, libraryId, "profile-first", value, false).get("createdCount"));
        value.put("content", "我喜欢英文讲解");
        assertEquals(1, externalMemory.add(agentId, libraryId, "profile-second", value, false).get("createdCount"));
        String current = memory.recall(agentId, "甲", Map.of(), "我喜欢什么讲解语言").toString();
        assertTrue(current.contains("英文"), "当前召回=" + current + "；条目=" + entries("甲")); assertFalse(current.contains("中文"));
        String history = memory.recall(agentId, "甲", Map.of(), "我以前和现在喜欢什么讲解语言").toString();
        assertTrue(history.contains("中文")); assertTrue(history.contains("英文"));
        assertTrue(history.contains("已替代"));
        assertTrue(memory.recall(agentId, "乙", Map.of(), "我以前喜欢什么讲解语言").isEmpty());
    }

    @Test
    void waitingTasksForOneEntityDoNotBlockAnotherEntity() {
        for (int index = 0; index < 6; index++) {
            MemoryTask item = new MemoryTask(); item.agentId = agentId; item.libraryId = libraryId; item.ruleId = ruleId;
            item.userKey = index == 5 ? "实体乙" : "实体甲"; item.sourceId = UUID.randomUUID().toString();
            item.status = index == 0 ? "RUNNING" : "PENDING"; item.attemptCount = 0; item.resultCount = 0;
            item.createdAt = LocalDateTime.now(); item.updatedAt = item.createdAt; item.expiresAt = item.createdAt.plusHours(1);
            tasks.insert(item);
        }
        boolean foundOther = false;
        for (MemoryTask ready : tasks.selectReady()) if ("实体乙".equals(ready.userKey)) foundOther = true;
        assertTrue(foundOther);
    }

    @Test
    void graphCombinesKnowledgeAndTheSameEntityMemory() throws Exception {
        ObjectNode kbBody = json.createObjectNode(); kbBody.put("knowledgeName", "联合调用知识库");
        long kb = ((Number) knowledge.save(null, kbBody).get("knowledgeId")).longValue();
        Map<String, Object> uploaded = uploadText(kb, "combined-doc", "Agent 核心组成包括模型、上下文和工具。");
        long version = ((Number) ((Map<?, ?>) uploaded.get("version")).get("versionId")).longValue();
        ObjectNode reason = json.createObjectNode(); reason.put("reason", "测试"); knowledge.versionAction(version, "PUBLISHED", reason);
        Agent agent = agents.selectById(agentId); agent.knowledgeId = kb; agents.updateById(agent);
        ObjectNode memoryInput = json.createObjectNode(); memoryInput.put("entityId", "甲"); memoryInput.put("ruleId", ruleId);
        memoryInput.put("type", "FACT"); memoryInput.put("content", "我喜欢茉莉花茶");
        externalMemory.add(agentId, libraryId, "combined-memory", memoryInput, false);
        String session = session("甲");
        Map<String, Object> result = graph.chat(agentId, "甲", session, "Agent 核心是什么？我喜欢什么茶？", Map.of());
        assertFalse(((List<?>) result.get("evidence")).isEmpty());
        assertTrue(result.get("memories").toString().contains("茉莉花茶"));
        assertEquals("QUEUED", ((Map<?, ?>) result.get("memoryWrite")).get("status"));
        assertEquals("CONTEXT", ((Map<?, ?>) result.get("dpl")).get("mode"));
    }

    /** 验证技能同时使用授权知识与当前实体记忆，其他实体不能读到该记忆。 */
    @Test
    void skillGraphUsesAuthorizedKnowledgeAndOnlyCurrentEntityMemory() throws Exception {
        ObjectNode kbBody = json.createObjectNode(); kbBody.put("knowledgeName", "技能联合知识库");
        long kb = ((Number) knowledge.save(null, kbBody).get("knowledgeId")).longValue();
        Map<String, Object> uploaded = uploadText(kb, "skill-combined-doc", "Agent 核心组成包括模型、上下文和工具。");
        long documentVersion = ((Number) ((Map<?, ?>) uploaded.get("version")).get("versionId")).longValue();
        ObjectNode reason = json.createObjectNode(); reason.put("reason", "隔离测试");
        knowledge.versionAction(documentVersion, "PUBLISHED", reason);
        Agent agent = agents.selectById(agentId); agent.knowledgeId = kb; agents.updateById(agent);

        ObjectNode fact = json.createObjectNode(); fact.put("entityId", "甲"); fact.put("ruleId", ruleId);
        fact.put("type", "FACT"); fact.put("content", "我喜欢茉莉花茶");
        externalMemory.add(agentId, libraryId, "skill-combined-memory", fact, false);

        String code = "combined-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> skill = skills.create(json.valueToTree(Map.of("code", code, "name", "联合检索技能", "description", "同时查询知识和当前用户记忆")));
        long skillId = ((Number) skill.get("id")).longValue();
        String markdown = "---\nname: " + code + "\ndescription: 查询授权知识与当前用户记忆\n---\n# 步骤\n结合资料回答。";
        Map<String, Object> draft = skills.createVersion(skillId, json.valueToTree(Map.of("versionNo", "1.0.0", "markdown", markdown,
                "knowledgeMode", "REQUIRE", "memoryMode", "REQUIRE")));
        long versionId = ((Number) draft.get("id")).longValue();
        skills.submit(skillId, versionId); skills.publish(skillId, versionId);
        skills.saveBinding(agentId, null, json.valueToTree(Map.of("skillId", skillId, "versionId", versionId, "triggerMode", "EXPLICIT")));
        ConsoleContext.set(new ConsoleIdentity(1, 1, 1, "test-admin", "TENANT_ADMIN", false, "", ""));

        String first = session("甲");
        Map<String, Object> result = graph.chatWithSkill(agentId, "甲", first, "Agent 核心是什么？我喜欢什么茶？", Map.of(), code, Map.of(), false);
        assertEquals(code, ((Map<?, ?>) result.get("skill")).get("code"));
        assertFalse(((List<?>) result.get("evidence")).isEmpty());
        assertTrue(result.get("memories").toString().contains("茉莉花茶"));
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) result.get("dpl")).get("useKnowledge")));
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) result.get("dpl")).get("useMemory")));

        String second = session("乙");
        Map<String, Object> other = graph.chatWithSkill(agentId, "乙", second, "Agent 核心是什么？我喜欢什么茶？", Map.of(), code, Map.of(), false);
        assertFalse(((List<?>) other.get("evidence")).isEmpty());
        assertFalse(other.get("memories").toString().contains("茉莉花茶"));
    }

    @Test
    void versionSwitchKeepsOldIndexAndRerankFailureKeepsVectorHits() throws Exception {
        ObjectNode kbBody = json.createObjectNode(); kbBody.put("knowledgeName", "无空档版本测试");
        long kb = ((Number) knowledge.save(null, kbBody).get("knowledgeId")).longValue();
        KnowledgeSettings config = knowledgeSettings.selectById(kb); config.embeddingModelId = 123L;
        knowledgeSettings.updateById(config);
        RetrievalModel model = new RetrievalModel(); model.id = 123L; model.dimension = 3;
        when(retrieval.require(123L, "EMBEDDING")).thenReturn(model);
        when(retrieval.vectorRequest(anyString(), any())).thenReturn(json.createObjectNode().put("has", true));
        when(retrieval.embed(eq(123L), anyList(), eq(false))).thenAnswer(new Answer<List<List<Double>>>() {
            public List<List<Double>> answer(InvocationOnMock call) {
                List<?> texts = call.getArgument(1); List<List<Double>> vectors = new ArrayList<List<Double>>();
                for (Object ignored : texts) vectors.add(List.of(0.1, 0.2, 0.3)); return vectors;
            }
        });
        ObjectNode reason = json.createObjectNode(); reason.put("reason", "测试");
        Map<String, Object> first = uploadText(kb, "versioned-doc", "旧版本：Agent 使用旧知识内容。");
        long firstId = ((Number) ((Map<?, ?>) first.get("version")).get("versionId")).longValue();
        knowledge.versionAction(firstId, "PUBLISHED", reason);
        for (int i = 0; i < 20 && !"INDEXED".equals(knowledgeVersions.selectById(firstId).vectorStatus); i++) knowledgeImpl.processIndexTasks();
        assertEquals("INDEXED", knowledgeVersions.selectById(firstId).vectorStatus);
        Map<String, Object> second = uploadText(kb, "versioned-doc", "新版本：Agent 使用新知识内容。");
        long secondId = ((Number) ((Map<?, ?>) second.get("version")).get("versionId")).longValue();
        knowledge.versionAction(secondId, "PUBLISHED", reason);
        KnowledgeVersion previous = knowledgeVersions.selectById(firstId);
        assertEquals("PUBLISHED", previous.publishStatus); assertEquals("INDEXED", previous.vectorStatus);
        ObjectNode textQuery = json.createObjectNode(); textQuery.put("knowledgeId", kb); textQuery.put("queryText", "Agent 使用旧知识");
        textQuery.put("recallMode", "SQL_FALLBACK");
        assertTrue(knowledge.recall(textQuery).get("hits").toString().contains("旧版本"));
        for (int i = 0; i < 20 && !"INDEXED".equals(knowledgeVersions.selectById(secondId).vectorStatus); i++) knowledgeImpl.processIndexTasks();
        assertEquals("INDEXED", knowledgeVersions.selectById(secondId).vectorStatus);
        assertEquals("OFFLINE", knowledgeVersions.selectById(firstId).publishStatus);
        @SuppressWarnings("unchecked") List<Map<String, Object>> chunks = (List<Map<String, Object>>) knowledge.chunks(secondId, 1, 20).get("list");
        long chunkId = ((Number) chunks.get(0).get("chunkId")).longValue();
        config = knowledgeSettings.selectById(kb); config.rerankModelId = 456L; knowledgeSettings.updateById(config);
        when(retrieval.embed(eq(123L), anyList(), eq(true))).thenReturn(List.of(List.of(0.1, 0.2, 0.3)));
        when(retrieval.vectorRequest(eq("/v2/vectordb/entities/search"), any())).thenReturn(
                json.createArrayNode().add(json.createObjectNode().put("id", chunkId).put("distance", 0.9)));
        when(retrieval.rerank(eq(456L), anyString(), anyList(), anyInt())).thenThrow(new IllegalStateException("模拟重排序故障"));
        ObjectNode vectorQuery = json.createObjectNode(); vectorQuery.put("knowledgeId", kb); vectorQuery.put("queryText", "Agent 新知识");
        vectorQuery.put("allowSqlFallback", true);
        Map<String, Object> result = knowledge.recall(vectorQuery);
        assertEquals("HYBRID", result.get("recallMode")); assertEquals("FAILED", result.get("rerankStatus"));
        assertTrue(result.get("hits").toString().contains("新版本"));
        doReturn(List.of(Map.of("index", 0, "score", 0.339))).when(retrieval)
                .rerank(eq(456L), anyString(), anyList(), anyInt());
        Map<String, Object> lowScore = knowledge.recall(vectorQuery);
        assertEquals("NO_HIT", lowScore.get("resultStatus"));
        assertTrue(((List<?>) lowScore.get("hits")).isEmpty());
        doReturn(List.of(Map.of("index", 0, "score", 0.40))).when(retrieval)
                .rerank(eq(456L), anyString(), anyList(), anyInt());
        assertEquals("HIT", knowledge.recall(vectorQuery).get("resultStatus"));
    }

    @Test
    void rechunkCreatesDraftWithoutReplacingPublishedVersion() throws Exception {
        ObjectNode kbBody = json.createObjectNode(); kbBody.put("knowledgeName", "安全分片测试");
        long kb = ((Number) knowledge.save(null, kbBody).get("knowledgeId")).longValue();
        Map<String, Object> uploaded = uploadText(kb, "rechunk-doc",
                "## 第 60 页\n\n# 工具示例\n\n示例正文。\n\n## 第 82 页\n\n3.1 用户记忆\n\n3.1.3 记忆格式\n\n记忆包含事实与来源。");
        long docId = ((Number) ((Map<?, ?>) uploaded.get("document")).get("documentId")).longValue();
        long firstVersion = ((Number) ((Map<?, ?>) uploaded.get("version")).get("versionId")).longValue();
        ObjectNode reason = json.createObjectNode(); reason.put("reason", "测试");
        knowledge.versionAction(firstVersion, "PUBLISHED", reason);
        ObjectNode params = json.createObjectNode(); params.put("chunkStrategy", "AUTO");
        Map<String, Object> preview = knowledge.previewRechunk(docId, params);
        params.put("previewHash", String.valueOf(preview.get("previewHash")));
        Map<String, Object> created = knowledge.createRechunkVersion(docId, params);
        Map<?, ?> next = (Map<?, ?>) created.get("version");
        assertEquals("DRAFT", next.get("publishStatus"));
        assertEquals("PUBLISHED", knowledgeVersions.selectById(firstVersion).publishStatus);
        assertEquals(2L, ((Number) knowledge.versions(docId, 1, 20).get("total")).longValue());
        params.put("previewHash", "invalid");
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { knowledge.createRechunkVersion(docId, params); }
        });
        assertEquals(2L, ((Number) knowledge.versions(docId, 1, 20).get("total")).longValue());
    }

    private Map<String, Object> uploadText(long kb, String code, String text) throws Exception {
        Map<String, String> params = new LinkedHashMap<String, String>(); params.put("knowledgeId", String.valueOf(kb));
        params.put("title", "测试文档"); params.put("documentCode", code); params.put("chunkStrategy", "AUTO");
        MockMultipartFile file = new MockMultipartFile("file", "test.txt", "text/plain", text.getBytes(StandardCharsets.UTF_8));
        String token = String.valueOf(previews.submit(file, params).get("jobId")); awaitPreview(token);
        return previews.commit(token);
    }

    @Test
    void resolvesPronounAcrossTurnsAndSeparatesUsers() {
        String session = session("甲");
        chat("甲", session, "我计划下周三去杭州出差");
        memory.processTasks();
        chat("甲", session, "那趟改到下周五");
        memory.processTasks();
        List<Map<String, Object>> rows = entries("甲");
        assertEquals(1, rows.size());
        assertEquals("下周五", rows.get(0).get("eventTime"));
        assertTrue(String.valueOf(rows.get(0).get("content")).contains("杭州"));
        assertTrue(memory.recall(agentId, "甲", Map.of(), "下周有哪些安排").toString().contains("结构化日期"));
        assertEquals(
                memory.recall(agentId, "甲", Map.of(), "下周有哪些安排"),
                memory.recallForDebug(agentId, "甲", Map.of(), "下周有哪些安排").get("memories"));
        assertTrue(memory.recall(agentId, "乙", Map.of(), "下周有哪些安排").isEmpty());
        assertEquals(
                1,
                memory.history(
                                libraryId,
                                Long.parseLong(String.valueOf(rows.get(0).get("entryId"))))
                        .size());
    }

    @Test
    void ambiguityRequiresManualSelectionWithinTheSameEntity() {
        String session = session("甲");
        chat("甲", session, "下周三去杭州出差，下周四去北京出差");
        memory.processTasks();
        chat("甲", session, "那趟改到下周五");
        memory.processTasks();
        List<Map<String, Object>> rows = entries("甲");
        long deferred = idWith(rows, "status", "DEFERRED");
        List<Map<String, Object>> candidates = memory.eventCandidates(libraryId, deferred);
        assertEquals(2, candidates.size());
        String otherSession = session("乙");
        chat("乙", otherSession, "我计划下周三去杭州出差");
        memory.processTasks();
        long foreign = idWith(entries("乙"), "status", "ACTIVE");
        try {
            memory.resolveEvent(libraryId, deferred, foreign);
            fail("不能关联其他实体的事件");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
        long hangzhou = idWith(candidates, "content", "杭州");
        memory.resolveEvent(libraryId, deferred, hangzhou);
        assertEquals("下周五", valueFor(entries("甲"), hangzhou, "eventTime"));
        assertEquals("SUPERSEDED", valueFor(entries("甲"), deferred, "status"));
        assertEquals(1, memory.history(libraryId, hangzhou).size());
    }

    @Test
    void lateOriginalResolvesEarlierDeferredChange() {
        answers.failuresRemaining = 3;
        String session = session("丙");
        chat("丙", session, "我计划下周三去杭州出差");
        memory.processTasks();
        memory.processTasks();
        memory.processTasks();
        MemoryTask failed =
                tasks.selectOne(
                        new QueryWrapper<MemoryTask>()
                                .eq("library_id", libraryId)
                                .eq("user_key", "丙")
                                .eq("status", "FAILED"));
        assertNotNull(failed);
        chat("丙", session, "那趟改到下周五");
        memory.processTasks();
        assertEquals("DEFERRED", entries("丙").get(0).get("status"));
        memory.retryTask(libraryId, failed.id);
        memory.processTasks();
        List<Map<String, Object>> rows = entries("丙");
        long active = idWith(rows, "status", "ACTIVE");
        assertEquals("下周五", valueFor(rows, active, "eventTime"));
        assertEquals(1, memory.history(libraryId, active).size());
        assertEquals("SUPERSEDED", valueFor(rows, idWith(rows, "status", "SUPERSEDED"), "status"));
    }

    @Test
    void shortMemoryWindowLimitsMessagesAndSlots() {
        ObjectNode options = json.createObjectNode();
        options.put("historyTurns", 1);
        options.put("voiceMode", "TEXT");
        options.put("voiceId", "stella");
        agentOptions.save(agentId, options);
        String session = session("窗口用户");
        graph.chat(agentId, "窗口用户", session, "语言=中文", Map.of());
        graph.chat(agentId, "窗口用户", session, "语气=温柔", Map.of());
        Map<String, Object> third = graph.chat(agentId, "窗口用户", session, "长度=简短", Map.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> dst = (Map<String, Object>) third.get("dst");
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) dst.get("slots");
        assertEquals(3, dst.get("historySize"));
        assertFalse(slots.containsKey("语言"));
        assertEquals("温柔", slots.get("语气"));
        options.put("historyTurns", 0);
        agentOptions.save(agentId, options);
        Map<String, Object> fourth = graph.chat(agentId, "窗口用户", session, "新值=测试", Map.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> latest = (Map<String, Object>) fourth.get("dst");
        @SuppressWarnings("unchecked")
        Map<String, String> latestSlots = (Map<String, String>) latest.get("slots");
        assertEquals(1, latest.get("historySize"));
        assertEquals(Map.of("新值", "测试"), latestSlots);
    }

    @Test
    void earlierConversationExcerptsAreEnabledPerAgentAndCanBeTurnedOff() {
        ObjectNode options = json.createObjectNode();
        options.put("historyTurns", 1); options.put("voiceMode", "TEXT"); options.put("voiceId", "stella");
        options.put("historyArchiveEnabled", true);
        assertEquals(true, agentOptions.save(agentId, options).get("historyArchiveEnabled"));
        String session = session("摘录用户");
        graph.chat(agentId, "摘录用户", session, "第一轮原话", Map.of());
        graph.chat(agentId, "摘录用户", session, "第二轮原话", Map.of());
        Map<String, Object> third = graph.chat(agentId, "摘录用户", session, "第三轮原话", Map.of());
        assertEquals(2, ((Map<?, ?>) third.get("dst")).get("archiveCount"));
        options.put("historyArchiveEnabled", false); agentOptions.save(agentId, options);
        Map<String, Object> fourth = graph.chat(agentId, "摘录用户", session, "第四轮原话", Map.of());
        assertEquals(0, ((Map<?, ?>) fourth.get("dst")).get("archiveCount"));
    }

    @Test
    void oneMessageSharesSourceAcrossRulesAndTaskCanBeQueried() {
        ObjectNode rule = json.createObjectNode(); rule.put("name", "第二条事实规则");
        rule.put("type", "FACT"); rule.put("autoUpdate", true); rule.putArray("fields");
        long second = Long.parseLong(String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode(); mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "userId"); mount.putArray("ruleIds").add(ruleId).add(second);
        memory.saveMount(agentId, libraryId, mount);
        List<Map<String, Object>> created = memory.enqueue(agentId, "甲", "会话", "我喜欢茶", Map.of(), List.of());
        assertEquals(2, created.size());
        assertEquals(created.get(0).get("sourceId"), created.get(1).get("sourceId"));
        long taskId = ((Number) created.get(0).get("taskId")).longValue();
        assertEquals("PENDING", memory.task(libraryId, taskId).get("status"));
    }

    @Test
    void externalMemoryHonorsEntityRulesAndIdempotency() {
        ObjectNode input = json.createObjectNode();
        input.put("entityId", "外部甲");
        input.put("ruleId", ruleId);
        input.put("type", "FACT");
        input.put("content", "我喜欢茉莉花茶");
        Map<String, Object> first =
                externalMemory.add(agentId, libraryId, "request-1", input, false);
        Map<String, Object> repeat =
                externalMemory.add(agentId, libraryId, "request-1", input, false);
        assertEquals(first.get("eventId"), repeat.get("eventId"));
        assertEquals(1, first.get("createdCount"));
        input.put("content", "我喜欢咖啡");
        try {
            externalMemory.add(agentId, libraryId, "request-1", input, false);
            fail("幂等键不能复用不同内容");
        } catch (MemoryConflictException expected) {
            assertNotNull(expected.getMessage());
        }
        ObjectNode query = json.createObjectNode();
        query.put("entityId", "外部甲");
        List<Map<String, Object>> found = externalMemory.search(agentId, libraryId, query);
        assertEquals(1, found.size());
        long entry = Long.parseLong(String.valueOf(found.get(0).get("entryId")));
        query.put("entityId", "外部乙");
        assertTrue(externalMemory.search(agentId, libraryId, query).isEmpty());
        try {
            externalMemory.delete(agentId, libraryId, entry, query);
            fail("不能删除其他实体的记忆");
        } catch (MemoryAccessDeniedException expected) {
            assertNotNull(expected.getMessage());
        }
        ObjectNode readOnly = json.createObjectNode();
        readOnly.put("accessMode", "READ_ONLY");
        readOnly.put("entityIdField", "userId");
        readOnly.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, readOnly);
        query.put("entityId", "外部甲");
        assertEquals(1, externalMemory.search(agentId, libraryId, query).size());
        try {
            externalMemory.delete(agentId, libraryId, entry, query);
            fail("只读挂载不能删除");
        } catch (MemoryAccessDeniedException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    void externalAsyncReportsCompletionAndRejectsOtherEntities() {
        ObjectNode input = json.createObjectNode();
        input.put("entityId", "异步甲");
        input.put("text", "我计划下周三去杭州出差");
        input.putArray("ruleIds").add(ruleId);
        Map<String, Object> submitted =
                externalMemory.add(agentId, libraryId, "async-1", input, true);
        assertEquals("ACCEPTED", submitted.get("status"));
        memory.processTasks();
        ObjectNode entity = json.createObjectNode();
        entity.put("entityId", "异步甲");
        Map<String, Object> completed =
                externalMemory.event(
                        agentId,
                        libraryId,
                        String.valueOf(submitted.get("eventId")),
                        entity,
                        false);
        assertEquals("COMPLETED", completed.get("status"));
        assertEquals(1, completed.get("createdCount"));
        entity.put("entityId", "异步乙");
        try {
            externalMemory.event(
                    agentId, libraryId, String.valueOf(submitted.get("eventId")), entity, false);
            fail("不同实体不能查看任务");
        } catch (MemoryAccessDeniedException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    void asyncPreviewCommitsExactlyTheReviewedContentOnce() throws Exception {
        ObjectNode body = json.createObjectNode();
        body.put("knowledgeName", "预览测试知识库");
        long kb = ((Number) knowledge.save(null, body).get("knowledgeId")).longValue();
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("knowledgeId", String.valueOf(kb));
        params.put("title", "已审阅文档");
        params.put("maxChunkLength", "100");
        params.put("overlapLength", "20");
        params.put("documentCode", "same-document");
        params.put("chunkStrategy", "AUTO");
        params.put("normalizeWhitespace", "true");
        String input = "# 设备管理\n\n## 如何启动？\n\n" + "用户审阅的内容。".repeat(40);
        MockMultipartFile file =
                new MockMultipartFile(
                        "file", "test.md", "text/markdown", input.getBytes(StandardCharsets.UTF_8));
        String token = String.valueOf(previews.submit(file, params).get("jobId"));
        params.put("title", "提交前尝试篡改");
        Map<String, Object> preview = awaitPreview(token);
        assertEquals(Boolean.TRUE, preview.get("contentBuffered"));
        assertEquals(0L, ((Number) knowledge.documents(kb, 1, 20).get("total")).longValue());
        Map<String, Object> first = previews.commit(token);
        Map<String, Object> second = previews.commit(token);
        assertEquals(first, second);
        @SuppressWarnings("unchecked")
        Map<String, Object> document = (Map<String, Object>) first.get("document");
        @SuppressWarnings("unchecked")
        Map<String, Object> version = (Map<String, Object>) first.get("version");
        assertEquals("已审阅文档", document.get("title"));
        assertEquals(1L, ((Number) knowledge.documents(kb, 1, 20).get("total")).longValue());
        assertEquals(
                1L,
                ((Number)
                                knowledge
                                        .versions(
                                                ((Number) document.get("documentId")).longValue(),
                                                1,
                                                20)
                                        .get("total"))
                        .longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> samples = (List<Map<String, Object>>) preview.get("chunkSamples");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> stored =
                (List<Map<String, Object>>)
                        knowledge
                                .chunks(((Number) version.get("versionId")).longValue(), 1, 20)
                                .get("list");
        assertEquals(samples.get(0).get("chunkText"), stored.get(0).get("chunkText"));
        assertTrue(String.valueOf(samples.get(0).get("metadataJson")).contains("设备管理"));
        assertEquals(samples.get(0).get("metadataJson"), stored.get(0).get("metadataJson"));
        ObjectNode reason = json.createObjectNode();
        reason.put("reason", "测试发布");
        long firstVersion = ((Number) version.get("versionId")).longValue();
        knowledge.versionAction(firstVersion, "PUBLISHED", reason);
        knowledge.versionAction(firstVersion, "PUBLISHED", reason);
        assertEquals(1, knowledge.tasks(kb).size());
        String nextToken = String.valueOf(previews.submit(file, params).get("jobId"));
        awaitPreview(nextToken);
        @SuppressWarnings("unchecked")
        Map<String, Object> nextVersion =
                (Map<String, Object>) previews.commit(nextToken).get("version");
        long secondVersion = ((Number) nextVersion.get("versionId")).longValue();
        knowledge.versionAction(secondVersion, "PUBLISHED", reason);
        knowledge.versionAction(firstVersion, "OFFLINE", reason);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> docs =
                (List<Map<String, Object>>) knowledge.documents(kb, 1, 20).get("list");
        assertEquals(secondVersion, ((Number) docs.get(0).get("currentVersionId")).longValue());
        assertEquals("PUBLISHED", docs.get(0).get("status"));
        String cancelled = String.valueOf(previews.submit(file, params).get("jobId"));
        awaitPreview(cancelled);
        previews.cancel(cancelled);
        try {
            previews.commit(cancelled);
            fail("已取消的预览不能提交");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private Map<String, Object> awaitPreview(String token) throws InterruptedException {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end) {
            Map<String, Object> value = previews.poll(token);
            if (!Boolean.TRUE.equals(value.get("pending"))) return value;
            Thread.sleep(50);
        }
        fail("预览没有在限定时间内完成");
        return Map.of();
    }

    private String session(String user) {
        String id = UUID.randomUUID().toString();
        sessions.add(new String[] {user, id});
        return id;
    }

    private void chat(String user, String session, String message) {
        graph.chat(agentId, user, session, message, Map.of());
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> entries(String user) {
        ObjectNode input = json.createObjectNode();
        input.put("externalUserId", user);
        input.put("page", 1);
        return (List<Map<String, Object>>) memory.entries(libraryId, input).get("items");
    }

    private long idWith(List<Map<String, Object>> rows, String key, String text) {
        for (Map<String, Object> row : rows)
            if (String.valueOf(row.get(key)).contains(text))
                return Long.parseLong(String.valueOf(row.get("entryId")));
        fail("没有找到预期的记忆条目");
        return 0;
    }

    private Object valueFor(List<Map<String, Object>> rows, long id, String key) {
        for (Map<String, Object> row : rows)
            if (Long.parseLong(String.valueOf(row.get("entryId"))) == id) return row.get(key);
        fail("没有找到记忆条目");
        return null;
    }

    private static final class Answers implements Answer<String> {
        int failuresRemaining;

        public String answer(InvocationOnMock call) {
            String system = call.getArgument(2);
            String message = call.getArgument(3);
            if (!system.contains("仅从本轮用户原话")) return "测试回答";
            if (message.equals("我计划下周三去杭州出差")) {
                if (failuresRemaining > 0) {
                    failuresRemaining--;
                    throw new IllegalStateException("模拟临时错误");
                }
                return "[{\"type\":\"EVENT\",\"content\":\"下周三去杭州出差\",\"eventTime\":\"下周三\",\"eventState\":\"PLANNED\",\"operation\":\"ADD\"}]";
            }
            if (message.equals("我计划下周四去北京出差"))
                return "[{\"type\":\"EVENT\",\"content\":\"下周四去北京出差\",\"eventTime\":\"下周四\",\"eventState\":\"PLANNED\",\"operation\":\"ADD\"}]";
            if (message.equals("下周三去杭州出差，下周四去北京出差"))
                return "[{\"type\":\"EVENT\",\"content\":\"下周三去杭州出差\","
                        + "\"eventTime\":\"下周三\",\"eventState\":\"PLANNED\"},"
                        + "{\"type\":\"EVENT\",\"content\":\"下周四去北京出差\","
                        + "\"eventTime\":\"下周四\",\"eventState\":\"PLANNED\"}]";
            if (message.equals("那趟改到下周五"))
                return "[{\"type\":\"EVENT\",\"content\":\"那趟改到下周五\",\"eventTime\":\"下周五\",\"eventState\":\"PLANNED\",\"operation\":\"UPDATE\",\"target\":\"\"}]";
            return "[]";
        }
    }
}
