package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemoryTask;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemoryTaskMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.GraphService;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.MemoryManagementService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;

/**
 * 在一次性测试库和独立调试线程中验证 LangGraph4j 的 RedisSaver 断点恢复。
 * <p>只关闭后台定时器，保留真实图、权限上下文、DEMO 适配器和读写记忆挂载。
 * 没有显式配置随机测试库时不加载 Spring，避免对开发库执行初始化。
 */
@EnabledIfEnvironmentVariable(
        named = "AIC4J_IT_DB",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}(?:\\?.*)?")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
            "spring.datasource.url=${AIC4J_IT_DB}",
            "app.graph.debug-ttl-minutes=75",
            "app.security.master-key-file=${AIC4J_IT_KEY}"
        })
class GraphV2BreakpointIntegrationTest {
    @Autowired private GraphService graph;
    @Autowired private RedissonClient redis;
    @Autowired private KeyNamingStrategy keys;
    @Autowired private AgentMapper agents;
    @Autowired private MemoryManagementService memory;
    @Autowired private MemoryTaskMapper tasks;
    @Autowired private MemoryEntryMapper entries;
    @Autowired private ObjectMapper json;
    @MockBean private TaskScheduler scheduler;
    private String runId;

    /**
     * 每次恢复前重新读取快照，模拟用户刷新页面后继续点击单步。
     * 同时验证旧检查点不能重放，其他成员不能查看、恢复或删除此线程。
     */
    @Test
    void resumeFromRedisAndRejectStaleOrForeignCheckpoints() {
        asMember(1L, 1L);
        String unique = UUID.randomUUID().toString();
        Agent agent = new Agent();
        agent.provider = "DEMO";
        agent.model = "local-demo";
        agent.name = "断点恢复-" + unique;
        agents.insert(agent);
        long libraryId = mountWritableLibrary(agent.id, unique);
        Map<String, Object> current = graph.startDebug(agent.id, "debug-" + unique, "我喜欢什么茶", Map.of());
        runId = (String) current.get("runId");
        assertEquals("PAUSED", current.get("status"));
        assertEquals("nlu", current.get("nextNode"));
        String thread = "v2-debug-1-member-1-" + runId;
        List<String> managed = RetainedRedisSaverTest.assertRetention(redis, keys, thread,
                (String) current.get("checkpointId"), 75);
        // 只缩短本测试随机线程的保留期。查看状态不续期，下次真正推进才续期。
        for (String key : managed) redis.getBucket(key).expire(Duration.ofMinutes(3));
        graph.debugState(runId);
        for (String key : managed) assertTrue(redis.getBucket(key).remainTimeToLive() <= 180_000);
        RScoredSortedSet<String> index = redis.getScoredSortedSet(managed.get(2), StringCodec.INSTANCE);
        String stale = UUID.randomUUID().toString();
        index.add(1, stale);
        List<String> visited = new ArrayList<>();
        while (!"COMPLETED".equals(current.get("status")) && visited.size() < 24) {
            Map<String, Object> saved = graph.debugState(runId);
            String checkpoint = (String) saved.get("checkpointId");
            assertFalse(checkpoint.isBlank());
            assertEquals(current.get("checkpointId"), checkpoint);
            visited.add((String) saved.get("nextNode"));
            current = graph.debugStep(runId, checkpoint);
            assertNotEquals(checkpoint, current.get("checkpointId"));
            List<?> trace = (List<?>) current.get("trace");
            assertEquals(visited.size(), trace.size());
            assertEquals(saved.get("nextNode"), ((Map<?, ?>) trace.get(trace.size() - 1)).get("node"));
            if (visited.size() == 1) {
                assertEquals("dst", current.get("nextNode"));
                RetainedRedisSaverTest.assertRetention(redis, keys, thread, (String) current.get("checkpointId"), 75);
                assertFalse(index.contains(stale));
                // 模拟索引最后一项对应的数据丢失，禁止静默恢复到上一步。
                index.add(Long.MAX_VALUE, stale);
                try {
                    assertThrows(MemoryConflictException.class, new Executable() {
                        @Override public void execute() { graph.debugState(runId); }
                    });
                } finally {
                    index.remove(stale);
                }
                assertEquals("调试状态已变化，请刷新后重试", rejectedStep(checkpoint).getMessage());
                String actual = (String) current.get("checkpointId");
                assertForeignDenied(1L, 2L, actual);
                assertForeignDenied(2L, 1L, actual);
                asMember(1L, 1L);
                assertEquals(actual, graph.debugState(runId).get("checkpointId"));
            }
        }
        assertEquals("COMPLETED", current.get("status"));
        assertTrue(visited.containsAll(List.of("nlu", "dst", "dpl", "skill", "context", "observe", "build", "nlg", "commit")));
        assertFalse(((String) current.get("response")).isBlank());
        assertEquals("调试已经完成", rejectedStep((String) current.get("checkpointId")).getMessage());
        // 即使库有自动提取规则和读写权限，单步调试也不得排队写入长期记忆。
        assertEquals(0L, tasks.selectCount(new QueryWrapper<MemoryTask>().eq("agent_id", agent.id)));
        assertEquals(0L, entries.selectCount(new QueryWrapper<MemoryEntry>().eq("library_id", libraryId)));
        graph.stopDebug(runId);
        for (String key : managed) assertFalse(redis.getBucket(key).isExists());
        assertInvisible();
        runId = null;
    }

    /**
     * 添加可写的事实规则和以 userId 为主体的挂载，确保测试真正经过长期记忆分支。
     *
     * @param agentId 此次测试独有的智能体
     * @param unique 随机标识，避免多个测试共享资源
     * @return 新建记忆库的编号，用于验证没有写入业务条目
     */
    private long mountWritableLibrary(long agentId, String unique) {
        ObjectNode library = json.createObjectNode().put("name", "断点测试-" + unique);
        long libraryId = Long.parseLong(String.valueOf(memory.saveLibrary(null, library).get("libraryId")));
        ObjectNode rule = json.createObjectNode().put("name", "断点事实").put("type", "FACT").put("autoUpdate", true);
        rule.putArray("fields");
        long ruleId = Long.parseLong(String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode().put("accessMode", "READ_WRITE").put("entityIdField", "userId");
        mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
        return libraryId;
    }

    /**
     * 切换工作区和管理端认证主体，保持角色一致以单独考察线程归属。
     *
     * @param tenant 租户编号
     * @param member 当前管理端成员编号
     */
    private void asMember(long tenant, long member) {
        TenantContext.set(tenant);
        ConsoleContext.set(new ConsoleIdentity(member, tenant, tenant, "test-admin", "TENANT_ADMIN", false, "", ""));
    }

    /**
     * 使用不同主体持有的正确检查点尝试恢复，停止操作只能作用于其自己的命名空间。
     *
     * @param tenant 其他工作区或原工作区
     * @param member 另一个成员或其他租户的同号成员
     * @param checkpoint 运行所有者当前可用的检查点
     */
    private void assertForeignDenied(long tenant, long member, String checkpoint) {
        asMember(tenant, member);
        assertInvisible();
        assertEquals("调试记录不存在或已停止", rejectedStep(checkpoint).getMessage());
        graph.stopDebug(runId);
    }

    /** 检查不可见的记录不会泄漏原始输入、节点轨迹或所有者身份。 */
    private void assertInvisible() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() {
                graph.debugState(runId);
            }
        });
        assertEquals("调试记录不存在或已停止", failure.getMessage());
    }

    /**
     * 对无效检查点调用真实单步接口，必须由后端直接拒绝。
     *
     * @param checkpoint 旧的、已结束的或属于其他主体的检查点
     * @return 接口抛出的异常，供调用方区分拒绝原因
     */
    private IllegalArgumentException rejectedStep(String checkpoint) {
        return assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() {
                graph.debugStep(runId, checkpoint);
            }
        });
    }

    /** 失败时也回到原始主体，只删除本测试创建的 Redis 调试线程。 */
    @AfterEach
    void cleanup() {
        try {
            asMember(1L, 1L);
            if (runId != null) graph.stopDebug(runId);
        } finally {
            ConsoleContext.clear();
            TenantContext.clear();
        }
    }
}
