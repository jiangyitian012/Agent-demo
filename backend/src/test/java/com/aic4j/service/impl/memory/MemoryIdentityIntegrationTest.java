package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemoryLibrary;
import com.aic4j.entity.MemoryTask;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemoryLibraryMapper;
import com.aic4j.mapper.MemoryTaskMapper;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.GraphService;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.security.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.annotation.Transactional;

/** 真实 MySQL 回归；只允许带所有权标记的随机测试库。 */
@EnabledIfEnvironmentVariable(
        named = "AIC4J_IT_DB", matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class MemoryIdentityIntegrationTest {
    @Autowired private MemoryManagementService memory;
    @Autowired private GraphService graph;
    @Autowired private ExternalSubjectService subjects;
    @Autowired private MemoryLibraryMapper libraries;
    @Autowired private MemoryEntryMapper entries;
    @Autowired private MemoryTaskMapper tasks;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    // 用例手动验证任务的归属和取消范围，避免后台线程抢先改变任务状态。
    @MockBean private TaskScheduler scheduler;

    /**
     * 查询并返回租户。
     */
    @BeforeEach void selectTenant() { TenantContext.set(1); }
    /**
     * 删除或清理租户。
     */
    @AfterEach void clearTenant() { TenantContext.clear(); }

    /**
     * 验证第三方实体预览按原始标识精确区分实体。
     */
    @Test
    void externalSubjectPreviewUsesTheExactIdentifier() {
        String original = subjects.preview(1L, "identity-a");
        assertNotEquals(original, subjects.preview(1L, "IDENTITY-A"));
        assertNotEquals(original, subjects.preview(1L, "identity-a "));
        assertNotEquals(subjects.preview(1L, "café"), subjects.preview(1L, "cafe\u0301"));
        assertEquals(original, subjects.scoped(1L, "identity-a"));
    }

    /**
     * 验证请求中的保留身份字段不能覆盖当前用户。
     */
    @Test
    void reservedIdentityFieldsCannotOverrideCurrentUser() {
        for (final String field : List.of("userId", "external_user_id")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    new org.junit.jupiter.api.function.Executable()
                    {
                        /**
                         * 执行当前操作并返回处理结果。
                         */
                        public void execute() {
                            graph.startDebug(1L, "entity-a", "检查身份", Map.of(field, "entity-b"));
                        }
                    });
            assertEquals("记忆用户标识必须与当前用户一致", error.getMessage());
        }
    }

    /**
     * 验证旧数据库排序规则下不同实体和各自任务取消范围仍保持隔离。
     */
    @Test
    void legacyCollationKeepsEntitiesAndTaskCancellationSeparate() {
        String owner = System.getenv("AIC4J_IT_OWNER");
        assertNotNull(owner);
        assertEquals(owner, jdbc.queryForObject("SELECT token FROM aic4j_test_owner WHERE token=?", String.class, owner));
        // 仅在已验证所有权的临时库中模拟历史排序规则。MySQL 的 MODIFY 必须显式保留字段注释。
        String definition = " MODIFY user_key VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL "
                + "COMMENT '记忆所属实体标识，第三方调用时为隔离后的内部用户标识'";
        jdbc.execute("ALTER TABLE ai_memory_entry" + definition);
        jdbc.execute("ALTER TABLE aic4j_memory_task" + definition);
        MemoryLibrary library = new MemoryLibrary();
        library.name = "实体隔离验证"; library.description = "临时测试"; libraries.insert(library);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String lower = "entity-" + suffix;
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        List<String> users = List.of(lower, upper, lower + " ", "café-" + suffix,
                "cafe\u0301-" + suffix, "cafe-" + suffix);
        for (String user : users) {
            MemoryEntry item = new MemoryEntry();
            item.libraryId = library.id; item.userKey = user; item.content = "属于该实体的测试记忆";
            entries.insert(item);
        }
        for (String user : users) assertEquals(1L, ((Number) search(library.id, user).get("total")).longValue());
        assertEquals(6L, ((Number) memory.subjects(library.id, "", 1, 20).get("total")).longValue());
        assertEquals(2L, ((Number) memory.subjects(library.id, lower, 1, 20).get("total")).longValue());
        assertEquals(1L, ((Number) memory.subjects(library.id, upper, 1, 20).get("total")).longValue());
        MemoryTask first = task(library.id, lower);
        MemoryTask second = task(library.id, upper);
        tasks.insert(first); tasks.insert(second);
        assertEquals(1, memory.forgetSubject(library.id, lower));
        assertEquals(0L, ((Number) search(library.id, lower).get("total")).longValue());
        for (int index = 1; index < users.size(); index++)
            assertEquals(1L, ((Number) search(library.id, users.get(index)).get("total")).longValue());
        assertEquals("CANCELLED", tasks.selectById(first.id).status);
        assertEquals("FAILED", tasks.selectById(second.id).status);
    }

    /**
     * 处理调度器Does Not Block Different实体Under历史Collation相关数据，并返回处理结果。
     */
    @Test
    @Transactional
    void schedulerDoesNotBlockDifferentEntitiesUnderLegacyCollation() {
        MemoryLibrary library = new MemoryLibrary();
        library.name = "任务隔离验证"; libraries.insert(library);
        String lower = "job-" + UUID.randomUUID().toString().substring(0, 8);
        MemoryTask first = task(library.id, lower);
        first.status = "RUNNING"; tasks.insert(first);
        MemoryTask second = task(library.id, lower.toUpperCase(java.util.Locale.ROOT));
        second.status = "PENDING"; tasks.insert(second);
        boolean selected = false;
        for (MemoryTask item : tasks.selectReady())
            if (second.id.equals(item.id)) selected = true;
        assertTrue(selected, "不同实体的任务不能相互阻塞");
    }

    /**
     * 执行记忆身份Integration测试操作处理并返回相应结果。
     * @param libraryId 记忆库或知识库标识。
     * @param user 当前用户信息。
     * @return 返回本次操作生成的结果字段映射。
     */
    private Map<String, Object> search(long libraryId, String user) {
        ObjectNode input = json.createObjectNode(); input.put("externalUserId", user);
        return memory.entries(libraryId, input);
    }

    /**
     * 处理任务相关数据，并返回处理结果。
     * @param libraryId 记忆库或知识库标识。
     * @param user 当前用户信息。
     * @return 返回本次处理得到的任务对象或结果。
     */
    private MemoryTask task(long libraryId, String user) {
        MemoryTask item = new MemoryTask();
        item.libraryId = libraryId; item.agentId = 1L; item.ruleId = 99999L;
        item.userKey = user; item.sourceId = "identity-test"; item.status = "FAILED";
        item.attemptCount = 1; item.resultCount = 0; item.createdAt = LocalDateTime.now();
        item.updatedAt = item.createdAt; item.expiresAt = item.createdAt.plusDays(1);
        return item;
    }
}
