package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Agent;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.GraphService;
import com.aic4j.service.PermissionService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;

/** 显式开启时使用只读数据库、真实模型和独立调试检查点验证真实图，绝不提交记忆任务。 */
@EnabledIfEnvironmentVariable(named = "AIC4J_REAL_GRAPH_AUDIT", matches = "1")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.sql.init.mode=never",
        "spring.datasource.hikari.connection-init-sql=SET SESSION TRANSACTION READ ONLY"
})
class RealGraphRoutingAuditTest {
    @Autowired private GraphService graph;
    @Autowired private AgentMapper agents;
    @Autowired private DataSource dataSource;
    // 仅隔离启动副作用；图节点、模型、知识库、记忆库和 RedisSaver 使用真实实现。
    @MockBean private PermissionService permissions;
    @MockBean private ConsoleAuthService consoleAuth;
    @MockBean private TaskScheduler scheduler;

    /**
     * 后端数据或处理对象，负责承载用例相关信息。
     */
    private static final class Case {
        final String name; final String message; final String userId; final boolean knowledge; final boolean memory;
        /**
         * 创建该组件实例并接收运行所需的依赖对象。
         * @param name 对象名称。
         * @param message 当前用户输入。
         * @param userId 长期记忆实体标识。
         * @param knowledge 知识库配置。
         * @param memory 记忆库配置。
         */
        Case(String name, String message, String userId, boolean knowledge, boolean memory) {
            this.name = name; this.message = message; this.userId = userId; this.knowledge = knowledge; this.memory = memory;
        }
    }

    /**
     * 执行Real图流程Routing Audit测试操作处理并返回相应结果。
     */
    @BeforeEach void prepare() {
        TenantContext.set(1);
        ConsoleContext.set(new ConsoleIdentity(1, 1, 1, "audit", "TENANT_ADMIN", false, "", ""));
        when(permissions.effective(any(ConsoleIdentity.class))).thenReturn(
                Set.of("tenant.graph.run", "tenant.agents.read", "tenant.knowledge.read", "tenant.memory.read"));
    }

    /**
     * 删除或清理Real图流程Routing Audit测试操作。
     */
    @AfterEach void clear() { ConsoleContext.clear(); TenantContext.clear(); }

    /**
     * 验证使用隔离数据模拟多轮真实对话时，不修改已有业务数据。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void simulateRealConversationsWithoutModifyingExistingData() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT @@session.transaction_read_only")) {
            assertTrue(result.next()); assertEquals(1, result.getInt(1), "审计数据库连接必须是只读事务");
        }
        long agentId = Long.parseLong(System.getenv().getOrDefault("AIC4J_REAL_GRAPH_AGENT", "11"));
        Agent agent = agents.selectById(agentId);
        assertNotNull(agent); assertEquals("DEEPSEEK", agent.provider); assertNotNull(agent.knowledgeId);
        String testUser = "aic4j-audit-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        List<Case> cases = List.of(
                new Case("偏好陈述", "我平常喜欢吃重辣、多麻的川菜食品", testUser, false, false),
                new Case("情绪闲聊", "今天有点累，想歇一会儿", testUser, false, false),
                new Case("否定偏好", "我不太喜欢吃香菜", testUser, false, false),
                new Case("明确提出记忆", "以后请叫我小王。", testUser, false, false),
                new Case("翻译请求", "请把这句话翻译成英文：我喜欢吃辣。", testUser, false, false),
                new Case("菜谱问答", "烟熏排骨怎么做，需要准备什么配料？", testUser, true, false),
                new Case("英文菜谱问答", "Please find the smoked ribs recipe in the Sichuan cookbook.", testUser, true, false),
                new Case("已有记忆", "你还记得我喜欢什么口味吗？", "sichuan-user-001", false, true),
                new Case("历史提问", "我之前问过你哪道菜？", "sichuan-user-001", false, true),
                new Case("知识结合记忆", "结合我之前说过的口味，推荐两道川菜。", "sichuan-user-001", true, true),
                new Case("本轮偏好加推荐", "我现在想吃清淡一点，推荐一道菜。", testUser, true, false));
        StringBuilder report = new StringBuilder();
        report.append("# 语义路由真实图流程自测\n\n")
                .append("测试时间：").append(java.time.LocalDateTime.now()).append("\n\n")
                .append("使用当前租户的「").append(agent.name).append("」、真实 DeepSeek 模型、实际知识库和记忆读取；")
                .append("使用图调试模式与 RedisSaver，数据库连接只读，调度和管理端权限服务在本测试中隔离。")
                .append("调试不创建长期记忆抽取任务；普通图多轮测试身份没有记忆写入权限。测试后清理专用检查点。\n\n");
        List<String> failures = new ArrayList<String>();
        for (Case sample : cases) {
            String runId = null;
            try {
                Map<String, Object> result = graph.startDebug(agentId, sample.userId, sample.message, Map.of());
                runId = String.valueOf(result.get("runId"));
                int steps = 0;
                // 新图还会经过观察、受限补查、生成校验和提交节点，保留硬上限防止意外循环。
                while (!"COMPLETED".equals(result.get("status")) && steps++ < 24)
                    result = graph.debugStep(runId, String.valueOf(result.get("checkpointId")));
                if (!"COMPLETED".equals(result.get("status"))) throw new IllegalStateException("图未在预期步数内完成");
                Map<?, ?> plan = Map.of(); Map<?, ?> retrieval = Map.of();
                Object rawTrace = result.get("trace");
                if (rawTrace instanceof List<?>) for (Object rawStep : (List<?>) rawTrace) {
                    if (!(rawStep instanceof Map<?, ?>)) continue;
                    Map<?, ?> step = (Map<?, ?>) rawStep;
                    Object rawOutput = step.get("output");
                    if (!(rawOutput instanceof Map<?, ?>)) continue;
                    Map<?, ?> output = (Map<?, ?>) rawOutput;
                    if (output.get("dpl") instanceof Map<?, ?>) plan = (Map<?, ?>) output.get("dpl");
                    if (output.get("retrieval") instanceof Map<?, ?>) retrieval = (Map<?, ?>) output.get("retrieval");
                }
                boolean knowledge = Boolean.TRUE.equals(plan.get("useKnowledge"));
                boolean memory = Boolean.TRUE.equals(plan.get("useMemory"));
                boolean matched = knowledge == sample.knowledge && memory == sample.memory;
                // 计划中写着“查询”不代表检索真的发生。阻止把澄清、服务故障或无权限统计为成功命中。
                if (sample.knowledge && !"HIT".equals(value(retrieval, "knowledgeStatus"))) matched = false;
                if (sample.memory && !"历史提问".equals(sample.name)
                        && !"READ".equals(value(retrieval, "memoryStatus"))) matched = false;
                if ("历史提问".equals(sample.name)
                        && !List.of("READ", "NO_HIT").contains(value(retrieval, "memoryStatus"))) matched = false;
                String response = String.valueOf(result.get("response"));
                if (!matched || response.isBlank() || "null".equals(response)) failures.add(sample.name);
                if ("历史提问".equals(sample.name) && (response.contains("你之前没问过")
                        || response.contains("你从未问过") || response.contains("你没有问过") || response.contains("你从来没有问过")))
                    failures.add("历史提问：不能把未找到记录当成从未发生");
                report.append("## ").append(sample.name).append("\n\n")
                        .append("**用户：** ").append(sample.message).append("\n\n")
                        .append("**智能体：**\n\n").append(response).append("\n\n")
                        .append("**实际执行：** 知识库=").append(knowledge ? "查询" : "未查询")
                        .append("（").append(value(retrieval, "knowledgeStatus")).append("），长期记忆=")
                        .append(memory ? "读取" : "未读取").append("（").append(value(retrieval, "memoryStatus"))
                        .append("），规划=").append(value(plan, "planningStatus"))
                        .append("；期望路由").append(matched ? "通过" : "不符合预期").append("。\n\n");
                System.out.println("REAL_GRAPH " + sample.name + ": " + (matched ? "PASS" : "MISMATCH")
                        + ", knowledge=" + knowledge + ", memory=" + memory + ", responseChars=" + response.length());
            } catch (Exception error) {
                failures.add(sample.name);
                report.append("## ").append(sample.name).append("\n\n**用户：** ").append(sample.message)
                        .append("\n\n**执行结果：** 测试失败：").append(error.getClass().getSimpleName()).append("\n\n");
                System.out.println("REAL_GRAPH " + sample.name + ": ERROR " + error.getClass().getSimpleName() + " " + error.getMessage());
            } finally {
                if (runId != null) try { graph.stopDebug(runId); }
                catch (RuntimeException error) { failures.add(sample.name + "检查点清理"); }
            }
        }
        // 另用普通图的独立会话验证两轮短期历史；无记忆写权限且数据库连接只读。
        String session = "audit-" + java.util.UUID.randomUUID().toString();
        String first = "我喜欢酸一点的口味。"; String second = "我刚才说自己喜欢什么口味？";
        boolean started = false;
        try {
            started = true;
            Map<String, Object> one = graph.chat(agentId, testUser, session, first);
            Map<String, Object> two = graph.chat(agentId, testUser, session, second);
            Map<?, ?> firstPlan = (Map<?, ?>) one.get("dpl"); Map<?, ?> secondPlan = (Map<?, ?>) two.get("dpl");
            boolean cleanRoute = !Boolean.TRUE.equals(firstPlan.get("useKnowledge")) && !Boolean.TRUE.equals(firstPlan.get("useMemory"))
                    && !Boolean.TRUE.equals(secondPlan.get("useKnowledge")) && !Boolean.TRUE.equals(secondPlan.get("useMemory"));
            boolean noWrite = one.get("memoryWrite") instanceof Map<?, ?> && two.get("memoryWrite") instanceof Map<?, ?>
                    && "NO_PERMISSION".equals(((Map<?, ?>) one.get("memoryWrite")).get("status"))
                    && "NO_PERMISSION".equals(((Map<?, ?>) two.get("memoryWrite")).get("status"));
            if (!cleanRoute) failures.add("普通图多轮会话");
            if (!noWrite) failures.add("普通图记忆写入隔离");
            report.append("## 普通图多轮会话\n\n**用户：** ").append(first).append("\n\n**智能体：**\n\n")
                    .append(one.get("response")).append("\n\n**用户：** ").append(second)
                    .append("\n\n**智能体：**\n\n").append(two.get("response"))
                    .append("\n\n**实际执行：** 两轮均无需知识或长期记忆检索：").append(cleanRoute ? "通过" : "不符合预期")
                    .append("；记忆写入隔离：").append(noWrite ? "通过" : "不符合预期").append("。\n\n");
            System.out.println("REAL_GRAPH 多轮会话: " + (cleanRoute ? "PASS" : "MISMATCH"));
        } catch (Exception error) {
            failures.add("普通图多轮会话");
            report.append("## 普通图多轮会话\n\n**执行结果：** 测试失败：").append(error.getClass().getSimpleName()).append("\n\n");
            System.out.println("REAL_GRAPH 多轮会话: ERROR " + error.getClass().getSimpleName() + " " + error.getMessage());
        } finally {
            if (started) try { graph.clearHistory(agentId, testUser, session); }
            catch (RuntimeException error) { failures.add("普通图测试会话清理"); }
        }
        report.append("## 测试结论\n\n").append(failures.isEmpty() ? "本次用例的预期路由、实际检索结果和隔离检查均通过。"
                : "以下场景需继续检查：" + failures).append("\n\n")
                .append("调试不写入长期记忆；对未来称呼的回复不代表已跨会话保存。知识库命中不等于内容完整，")
                .append("烟熏排骨的配料和步骤仍可能分散在不同片段中。模型回复需结合原始资料核对。\n");
        Path reportPath = Path.of(System.getenv("AIC4J_REAL_GRAPH_REPORT")).toAbsolutePath().normalize();
        Files.writeString(reportPath, report.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        System.out.println("REAL_GRAPH_REPORT=" + reportPath);
        assertTrue(failures.isEmpty(), "以下场景未通过：" + failures);
    }

    /**
     * 处理值相关数据，并返回处理结果。
     * @param source 数据来源。
     * @param key 映射键。
     * @return 返回处理后的值文本或标识。
     */
    private String value(Map<?, ?> source, String key) {
        Object result = source.get(key);
        return result == null ? "—" : String.valueOf(result);
    }
}
