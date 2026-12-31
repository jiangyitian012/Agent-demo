package com.aic4j.service.impl.memory;

import com.aic4j.service.impl.conversation.GraphFixtureCleanup;
import com.aic4j.service.impl.knowledge.KnowledgeManagementServiceImpl;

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
class MemoryEventIntegrationTest extends GraphFixtureCleanup {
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

    /**
     * 更新setup并返回处理结果。
     */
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

    /**
     * 每个测试后清除本测试登记的图会话检查点和记忆任务，并移除线程身份上下文。
     */
    @AfterEach
    void cleanupCheckpoints() {
        try {
            for (String[] item : sessions) graph.clearHistory(agentId, item[0], item[1]);
            sessions.clear();
            tasks.delete(new QueryWrapper<MemoryTask>().eq("library_id", libraryId));
        } finally { TenantContext.clear(); ConsoleContext.clear(); }
    }

    /** 重放控制器构造的可信请求，测试不依赖前端可以看到图状态。 */
    private Map<String, Object> replayInternal(String subject, Map<String, Object> key, OpenChatController.ChatRequest request) {
        Map<String, Object> result = graph.run(new com.aic4j.service.GraphTurn(agentId, subject, request.sessionId(), request.message(),
                Map.of("userId", subject), request.userId(), Map.of(), Map.of(), null, false,
                ((Number) key.get("id")).longValue(), null, null, null, request.requestId(), null, false));
        trackGraph(agentId, result);
        return result;
    }

    /**
     * 同一请求号重放只读取回执，不重复增加会话轮数和记忆抽取任务。
     * 清除历史之后，即使重用请求号也不能读到之前的回答。
     */
    @Test
    void idempotentChatAndHistoryCleanup() {
        String user = "回执测试";
        String session = session(user);
        String id = UUID.randomUUID().toString();
        com.aic4j.service.GraphTurn turn = new com.aic4j.service.GraphTurn(agentId, user, session,
                "我喜欢茉莉花茶", Map.of(), user, Map.of(), Map.of(), null, false, 0, null, null, null, id, null, false);
        Map<String, Object> first = graph.run(turn);
        Map<String, Object> replay = graph.run(turn);
        assertEquals(first.get("turnId"), replay.get("turnId"));
        assertEquals(first.get("response"), replay.get("response"));
        assertEquals(1L, tasks.selectCount(new QueryWrapper<MemoryTask>().eq("library_id", libraryId)
                .eq("source_id", first.get("turnId"))));
        Map<String, Object> next = graph.chat(agentId, user, session, "你好", Map.of());
        assertEquals(2, ((Map<?, ?>) next.get("dst")).get("turn"));
        graph.clearHistory(agentId, user, session);
        assertTrue(graph.history(agentId, user, session).isEmpty());
        com.aic4j.service.GraphTurn clean = new com.aic4j.service.GraphTurn(agentId, user, session,
                "你好", Map.of(), user, Map.of(), Map.of(), null, false, 0, null, null, null, id, null, false);
        Map<String, Object> fresh = graph.run(clean);
        assertNotEquals(first.get("turnId"), fresh.get("turnId"));
        assertEquals(1, ((Map<?, ?>) fresh.get("dst")).get("turn"));
        assertEquals("NOT_QUEUED", ((Map<?, ?>) fresh.get("memoryWrite")).get("status"));
    }

    /**
     * 验证不同第三方接入方的实体隔离，凭据轮换后仍保留原有命名空间。
     */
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
        OpenChatController.ChatRequest request = new OpenChatController.ChatRequest(agentId, null, "相同用户", session, "我喜欢什么茶？", Map.of(), null, null, null, "same-question");
        Map<String, Object> firstChat = openChat.chat(first, request);
        Map<String, Object> secondChat = openChat.chat(second, request);
        // 开放接口隐藏原始记忆。通过同一请求的内部加密回执检查两位主体实际召回的数据。
        for (Map<String, Object> chat : List.of(firstChat, secondChat)) {
            assertEquals("same-question", chat.get("requestId"));
            for (String name : List.of("memories", "trace", "threadId", "dpl", "skill", "tool"))
                assertFalse(chat.containsKey(name));
        }
        Map<String, Object> firstState = replayInternal(firstInternal, firstKey, request);
        Map<String, Object> secondState = replayInternal(secondInternal, secondKey, request);
        assertTrue(String.valueOf(firstState.get("memories")).contains("茉莉花茶"));
        assertTrue(((List<?>) secondState.get("memories")).isEmpty());
        assertEquals(firstChat.get("response"), firstState.get("response"));
        assertEquals(secondChat.get("response"), secondState.get("response"));
        Map<?, ?> write = (Map<?, ?>) firstChat.get("memoryWrite");
        Map<?, ?> task = (Map<?, ?>) ((List<?>) write.get("tasks")).get(0);
        long taskId = ((Number) task.get("taskId")).longValue();
        assertEquals("PENDING", openMemory.task(agentId, libraryId, taskId, first, subject).get("status"));
        assertThrows(MemoryAccessDeniedException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 使用另一接入方的用户令牌查询任务，供断言验证任务隔离。
             */
            public void execute() { openMemory.task(agentId, libraryId, taskId, second, subject); }
        });
        Map<String, Object> rotated = accessKeys.rotate(((Number) firstKey.get("id")).longValue());
        String replacementCredential = "Bearer " + rotated.get("token");
        String replacement = "Bearer " + userTokens.issue(replacementCredential, agentId, "相同用户", 900).get("accessToken");
        assertThrows(SecurityException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 使用已轮换的旧接入凭据进行认证，供断言验证旧凭据失效。
             */
            public void execute() { accessKeys.authenticate(firstCredential, agentId); }
        });
        assertEquals(1, ((List<?>) openMemory.search(agentId, libraryId, replacement, subject).get("items")).size());
        assertEquals("PENDING", openMemory.task(agentId, libraryId, taskId, replacement, subject).get("status"));
        assertEquals(1L, ((Number) memory.subjects(libraryId, "相同用户", 1, 20).get("total")).longValue());
    }

    /**
     * 验证已有会话切换到其他自定义记忆实体时要求新建会话。
     */
    @Test
    void switchingCustomEntityRequiresNewSession() {
        ObjectNode mount = json.createObjectNode(); mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "customerId"); mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
        String session = session("操作员");
        graph.chat(agentId, "操作员", session, "我喜欢绿茶", Map.of("customerId", "客户甲"));
        assertThrows(MemoryConflictException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 在已有会话内改用另一记忆实体，供断言验证实体绑定冲突。
             */
            public void execute() { graph.chat(agentId, "操作员", session, "继续", Map.of("customerId", "客户乙")); }
        });
        String other = session("操作员");
        Map<String, Object> result = graph.chat(agentId, "操作员", other, "继续", Map.of("customerId", "客户乙"));
        assertTrue(((List<?>) result.get("memories")).isEmpty());
    }

    /**
     * 验证实际实体未变化时，可省略可选的实体别名。
     */
    @Test
    void unchangedEffectiveEntityCanOmitOptionalAlias() {
        String session = session("甲");
        graph.chat(agentId, "甲", session, "第一轮", Map.of("userId", "甲"));
        Map<String, Object> result = graph.chat(agentId, "甲", session, "第二轮", Map.of());
        assertEquals(2, ((Map<?, ?>) result.get("dst")).get("turn"));
    }

    /**
     * 验证会话只有一个实体时，自定义实体可以使用近期原话解析事件指代。
     */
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

    /**
     * 验证缺少记忆写权限的管理端对话不能创建长期记忆写入任务。
     */
    @Test
    void consoleConversationCannotWriteMemoryWithoutPermission() {
        String sessionId = session("只读用户");
        ConsoleContext.set(new ConsoleIdentity(-1, 1, 1, "readonly", "TENANT_MEMBER", false, "", ""));
        Map<String, Object> result = graph.chat(agentId, "只读用户", sessionId, "我喜欢茉莉花茶", Map.of());
        Map<?, ?> write = (Map<?, ?>) result.get("memoryWrite");
        assertEquals("NO_PERMISSION", write.get("status"));
        assertEquals(0L, tasks.selectCount(new QueryWrapper<MemoryTask>().eq("library_id", libraryId)));
    }

    /**
     * 验证无关的长期记忆不会进入本轮图上下文。
     */
    @Test
    void unrelatedMemoryIsNotPassedIntoTheGraph() {
        ObjectNode input = json.createObjectNode(); input.put("entityId", "甲"); input.put("ruleId", ruleId);
        input.put("type", "FACT"); input.put("content", "我喜欢茉莉花茶");
        externalMemory.add(agentId, libraryId, "memory-relevance", input, false);
        assertTrue(memory.recall(agentId, "甲", Map.of(), "今天的天气如何").isEmpty());
        assertTrue(memory.recall(agentId, "甲", Map.of(), "我喜欢什么茶").toString().contains("茉莉花茶"));
    }

    /**
     * 验证历史画像只在明确询问历史时返回，并保持实体隔离。
     */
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

    /**
     * 验证一个实体的等待任务不会阻塞其他实体的任务。
     */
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

    /**
     * 复现文档中的“上次提到的那本书”案例。两本资料均有第三章，只有甲拥有书名记忆。
     * 验证乙不会得到甲的书名，甲也不能混入另一份已发布文档。
     *
     * @throws Exception 预览、发布或执行图失败时报告测试错误
     */
    @Test
    void locateOnlyTheRememberedBookBeforeLookingUpChapter() throws Exception {
        long kb = ((Number) knowledge.save(null, json.createObjectNode()
                .put("knowledgeName", "图依赖检索案例")).get("knowledgeId")).longValue();
        ObjectNode reason = json.createObjectNode().put("reason", "限定文档测试");
        long selected = 0;
        for (String title : List.of("图编排指南", "向量检索指南")) {
            Map<String, Object> upload = uploadText(kb, UUID.randomUUID().toString(),
                    "第三章讲了什么？第三章专门说明" + title + "的实现原理。", title);
            long version = ((Number) ((Map<?, ?>) upload.get("version")).get("versionId")).longValue();
            knowledge.versionAction(version, "PUBLISHED", reason);
            if ("图编排指南".equals(title)) selected = version;
        }
        Agent agent = agents.selectById(agentId);
        agent.knowledgeId = kb;
        agents.updateById(agent);
        ObjectNode fact = json.createObjectNode().put("entityId", "甲").put("ruleId", ruleId)
                .put("type", "FACT").put("content", "我上次提到的书名是《图编排指南》");
        externalMemory.add(agentId, libraryId, "target-book", fact, false);
        String question = "上次我提到的那本书，第三章讲了什么？";
        Map<String, Object> result = graph.chat(agentId, "甲", session("甲"), question, Map.of());
        assertEquals("MEMORY_FIRST", ((Map<?, ?>) result.get("dpl")).get("dependency"));
        assertEquals("RESOLVED", ((Map<?, ?>) result.get("retrieval")).get("documentResolution"),
                String.valueOf(result.get("retrieval")));
        List<?> references = (List<?>) result.get("evidence");
        assertFalse(references.isEmpty());
        for (Object item : references)
            assertEquals(selected, ((Number) ((Map<?, ?>) item).get("versionId")).longValue());
        Map<String, Object> other = graph.chat(agentId, "乙", session("乙"), question, Map.of());
        assertEquals("CLARIFIED", ((Map<?, ?>) other.get("commit")).get("status"));
        assertTrue(((List<?>) other.get("evidence")).isEmpty());
        assertFalse(other.get("response").toString().contains("图编排指南"));
        assertEquals("NOT_QUEUED", ((Map<?, ?>) other.get("memoryWrite")).get("status"));
    }

    /**
     * 验证图流程可组合知识证据和当前实体的长期记忆。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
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

    /** 验证技能同时使用授权知识与当前实体记忆，其他实体不能读到该记忆。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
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

    /**
     * 验证新版本切换期间保留旧索引，重排序失败时保留向量召回结果。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void versionSwitchKeepsOldIndexAndRerankFailureKeepsVectorHits() throws Exception {
        ObjectNode kbBody = json.createObjectNode(); kbBody.put("knowledgeName", "无空档版本测试");
        long kb = ((Number) knowledge.save(null, kbBody).get("knowledgeId")).longValue();
        KnowledgeSettings config = knowledgeSettings.selectById(kb); config.embeddingModelId = 123L;
        knowledgeSettings.updateById(config);
        RetrievalModel model = new RetrievalModel(); model.id = 123L; model.dimension = 3;
        when(retrieval.require(123L, "EMBEDDING")).thenReturn(model);
        when(retrieval.vectorRequest(anyString(), any())).thenReturn(json.createObjectNode().put("has", true));
        when(retrieval.embed(eq(123L), anyList(), eq(false))).thenAnswer(new Answer<List<List<Double>>>()
        {
            /**
             * 模拟向量模型：为每条输入文本返回一条固定的三维向量。
             *
             * @param call Mockito 捕获的向量化调用，第二个参数为输入文本列表
             * @return 数量与输入一致的测试向量列表
             */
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

    /**
     * 验证重新分片创建草稿版本时不会替换当前已发布版本。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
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
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 提交不匹配的预览指纹，供断言验证不会创建新版本。
             */
            public void execute() { knowledge.createRechunkVersion(docId, params); }
        });
        assertEquals(2L, ((Number) knowledge.versions(docId, 1, 20).get("total")).longValue());
    }

    /**
     * 构造文本文件，等待异步预览完成后提交，用于准备知识库集成测试数据。
     *
     * @param kb 目标知识库标识
     * @param code 文档编码
     * @param text 文件正文
     * @return 已保存的文档、草稿版本和分片信息
     * @throws Exception 预览等待或提交失败时交由测试框架报告
     */
    private Map<String, Object> uploadText(long kb, String code, String text) throws Exception {
        return uploadText(kb, code, text, "测试文档");
    }

    /** 指定真实的文档标题，使多个已发布版本可用于检验标题消歧。 */
    private Map<String, Object> uploadText(long kb, String code, String text, String title) throws Exception {
        Map<String, String> params = new LinkedHashMap<String, String>(); params.put("knowledgeId", String.valueOf(kb));
        params.put("title", title); params.put("documentCode", code); params.put("chunkStrategy", "AUTO");
        MockMultipartFile file = new MockMultipartFile("file", "test.txt", "text/plain", text.getBytes(StandardCharsets.UTF_8));
        String token = String.valueOf(previews.submit(file, params).get("jobId")); awaitPreview(token);
        return previews.commit(token);
    }

    /**
     * 验证跨轮事件代词可以解析，同时不同用户的事件相互隔离。
     */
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

    /**
     * 验证多个事件存在歧义时需要人工选择，候选限定在同一实体内。
     */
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

    /**
     * 验证原事件较晚完成抽取时，可继续处理时间更晚的待关联变更。
     */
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

    /**
     * 验证短期记忆轮数限制同时作用于会话消息和槽位。
     */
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

    /**
     * 验证较早会话摘录按智能体配置启用，并能关闭。
     */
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

    /**
     * 验证一条消息按多个规则创建的任务共享来源标识，且任务可查询。
     */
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

    /**
     * 验证第三方记忆写入遵循实体、规则授权和幂等要求。
     */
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

    /**
     * 验证第三方异步任务报告完成状态，并拒绝其他实体查询。
     */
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

    /**
     * 验证异步预览只提交已审核内容，并避免重复提交。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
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
        // 预览尚未写库，以 unitKey 表示条目。提交才会生成 unitId，召回阶段靠它回取完整条目。
        // 单独核实这个新增外键实际指向审核的文档、版本和标题，其余字段按完整 JSON 树逐项比较。
        ObjectNode reviewed = (ObjectNode) json.readTree(String.valueOf(samples.get(0).get("metadataJson")));
        ObjectNode saved = (ObjectNode) json.readTree(String.valueOf(stored.get(0).get("metadataJson")));
        assertFalse(reviewed.has("unitId"));
        assertTrue(saved.path("unitId").isIntegralNumber() && saved.path("unitId").asLong() > 0);
        Map<String, Object> unit = knowledge.unit(saved.path("unitId").asLong());
        assertEquals(kb, unit.get("knowledgeId"));
        assertEquals(document.get("documentId"), unit.get("documentId"));
        assertEquals(version.get("versionId"), unit.get("versionId"));
        assertEquals(reviewed.path("unitTitle").asText(), unit.get("title"));
        assertEquals(unit.get("unitId"), saved.remove("unitId").asLong());
        assertEquals(reviewed, saved);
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

    /**
     * 轮询异步预览结果，最多等待 15 秒；超时则使测试失败。
     *
     * @param token 当前租户的预览任务标识
     * @return 解析完成后的预览结果
     * @throws InterruptedException 测试等待期间线程被中断时抛出
     */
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

    /**
     * 生成测试会话标识，并登记用户和会话，供测试结束后清理检查点。
     *
     * @param user 会话使用的用户或实体标识
     * @return 新生成的会话标识
     */
    private String session(String user) {
        String id = UUID.randomUUID().toString();
        sessions.add(new String[] {user, id});
        return id;
    }

    /**
     * 使用测试智能体发送一轮对话，不额外指定记忆实体字段。
     *
     * @param user 会话使用的用户或实体标识
     * @param session 测试会话标识
     * @param message 本轮用户原话
     */
    private void chat(String user, String session, String message) {
        graph.chat(agentId, user, session, message, Map.of());
    }

    /**
     * 查询测试记忆库中指定实体的第一页记忆条目。
     *
     * @param user 长期记忆实体标识
     * @return 当前页记忆条目视图
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> entries(String user) {
        ObjectNode input = json.createObjectNode();
        input.put("externalUserId", user);
        input.put("page", 1);
        return (List<Map<String, Object>>) memory.entries(libraryId, input).get("items");
    }

    /**
     * 在测试结果中查找指定字段包含目标文本的条目，找不到时使测试失败。
     *
     * @param rows 记忆条目视图列表
     * @param key 要检查的字段名称
     * @param text 字段中应包含的文本
     * @return 首个匹配条目的数字标识
     */
    private long idWith(List<Map<String, Object>> rows, String key, String text) {
        for (Map<String, Object> row : rows)
            if (String.valueOf(row.get(key)).contains(text))
                return Long.parseLong(String.valueOf(row.get("entryId")));
        fail("没有找到预期的记忆条目");
        return 0;
    }

    /**
     * 按条目标识读取测试结果中的指定字段，找不到条目时使测试失败。
     *
     * @param rows 记忆条目视图列表
     * @param id 目标记忆条目标识
     * @param key 要读取的字段名称
     * @return 指定字段的值
     */
    private Object valueFor(List<Map<String, Object>> rows, long id, String key) {
        for (Map<String, Object> row : rows)
            if (Long.parseLong(String.valueOf(row.get("entryId"))) == id) return row.get(key);
        fail("没有找到记忆条目");
        return null;
    }

    /**
     * 模拟模型对固定消息的回答与事件提取结果，支持人为触发临时失败以验证重试。
     */
    private static final class Answers implements Answer<String> {
        int failuresRemaining;

        /**
         * 根据系统提示词和用户原话返回预设回答或事件抽取 JSON。
         * 配置了剩余失败次数时，指定消息先抛出模拟异常。
         *
         * @param call Mockito 捕获的模型调用，包含系统提示词和用户消息
         * @return 固定回答或测试用事件抽取 JSON
         */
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
