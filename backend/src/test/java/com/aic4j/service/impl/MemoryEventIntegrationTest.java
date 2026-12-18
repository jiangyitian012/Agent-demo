package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryTask;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryTaskMapper;
import com.aic4j.service.AgentOptionsService;
import com.aic4j.service.GraphService;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.KnowledgeUploadPreviewService;
import com.aic4j.service.MemoryAccessDeniedException;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.MemoryExternalService;
import com.aic4j.service.ModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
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
    @MockBean private ModelService models;
    @MockBean private TaskScheduler scheduler;
    private long libraryId;
    private long agentId;
    private long ruleId;
    private final List<String[]> sessions = new ArrayList<String[]>();
    private final Answers answers = new Answers();

    @BeforeEach
    void setup() {
        reset(models);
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
        for (String[] item : sessions) graph.clearHistory(agentId, item[0], item[1]);
        sessions.clear();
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
