package com.aic4j.service.impl.memory;

import com.aic4j.service.impl.model.ModelServiceImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemoryRule;
import com.aic4j.entity.MemoryTask;
import com.aic4j.entity.ModelConfig;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemoryTaskMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.GraphService;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariables;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;

/** 仅在具备所有权标记的临时库中运行真实模型、真实写入和跨会话读取。 */
@EnabledIfEnvironmentVariables({
        @EnabledIfEnvironmentVariable(named = "AIC4J_REAL_MEMORY_AUDIT", matches = "1"),
        @EnabledIfEnvironmentVariable(named = "AIC4J_IT_DB",
                matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=${AIC4J_IT_DB}",
        "app.security.master-key-file=${AIC4J_IT_KEY}"
})
class RealPreferenceMemoryAuditTest {
    @Autowired private GraphService graph;
    @Autowired private MemoryManagementServiceImpl memory;
    @Autowired private AgentMapper agents;
    @Autowired private MemoryEntryMapper entries;
    @Autowired private MemoryTaskMapper tasks;
    @Autowired private ModelConfigMapper configs;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private MemoryEvidenceExtractor extractor;
    // 隔离启动时的调度与账号初始化；图、模型、记忆服务和数据库均使用真实实现。
    @MockBean private TaskScheduler scheduler;
    @MockBean private ConsoleAuthService consoleAuth;
    @MockBean private PermissionService permissions;
    @SpyBean private ModelServiceImpl realModels;

    private final List<String[]> sessions = new ArrayList<String[]>();
    private final List<String> failures = new ArrayList<String>();
    private final Map<String, List<String>> extractionOutputs = new LinkedHashMap<String, List<String>>();
    private final Map<String, List<String>> reviewOutputs = new LinkedHashMap<String, List<String>>();
    private final StringBuilder report = new StringBuilder();
    private long agentId;
    private long libraryId;

    /** 模拟不同表述并核对真实持久化内容，以及新会话中的实际召回与回复。 */
    @Test
    void writesAndRecallsVerbatimPreferencesWithRealModel() throws Exception {
        TenantContext.set(1);
        ConsoleContext.set(new ConsoleIdentity(1, 1, 1, "memory-audit", "TENANT_ADMIN", false, "", ""));
        when(permissions.effective(any(ConsoleIdentity.class))).thenReturn(
                Set.of("tenant.graph.run", "tenant.agents.read", "tenant.memory.read", "tenant.memory.write"));
        report.append("# 正向与否定偏好：真实模型记忆写入及跨会话测试\n\n")
                .append("测试时间：").append(java.time.LocalDateTime.now()).append("\n\n")
                .append("实际使用 LangGraph4j 图、DeepSeek、记忆抽取任务、MySQL 和 RedisSaver。")
                .append("写入独立临时数据库；模型配置从现有库以只读连接取得密文，测试不修改现有记录。")
                .append("调度器在测试中停用，由测试显式处理任务。每轮使用独立会话，测试后清理检查点。\n\n");
        try {
            // 仅捕获本测试合成输入的抽取候选；模型调用仍使用原始实现。
            doAnswer(new Answer<String>() {
                public String answer(InvocationOnMock invocation) throws Throwable {
                    String result = (String) invocation.callRealMethod();
                    String prompt = invocation.getArgument(2);
                    String input = invocation.getArgument(3);
                    if (prompt.contains("规则类型：") && input != null) {
                        if (!extractionOutputs.containsKey(input))
                            extractionOutputs.put(input, new ArrayList<String>());
                        extractionOutputs.get(input).add(result);
                    }
                    if (prompt.contains("长期记忆语义复核") && input != null) {
                        String original = json.readTree(input).path("source").asText("");
                        if (!reviewOutputs.containsKey(original))
                            reviewOutputs.put(original, new ArrayList<String>());
                        reviewOutputs.get(original).add(result);
                    }
                    return result;
                }
            }).when(realModels).chat(anyString(), anyString(), anyString(), anyString());
            verifyOwnedDatabase();
            ModelConfig model = copyReadOnlyModel();
            configureAgent(model);
            String prefix = "preference-audit-" + UUID.randomUUID().toString().substring(0, 8);
            String firstUser = prefix + "-a";
            String secondUser = prefix + "-b";
            String englishUser = prefix + "-c";
            writePreference("正向口味偏好", firstUser, "我平常喜欢吃重辣、多麻的川菜食品");
            writePreference("否定及程度", firstUser, "我不太喜欢吃香菜");
            writePreference("另一用户的否定偏好", secondUser, "我一点也不喜欢吃甜食");
            writePreference("英文否定及程度", englishUser, "I don't really like cilantro.");
            readPreference("跨会话读取两条偏好", firstUser,
                    "请回忆并尽量原样复述我之前说过的川菜口味和香菜喜好。",
                    List.of("我平常喜欢吃重辣、多麻的川菜食品", "我不太喜欢吃香菜"),
                    List.of("我一点也不喜欢吃甜食", "I don't really like cilantro."));
            readPreference("不同用户的跨会话读取", secondUser,
                    "我之前说过自己对甜食的喜好吗？", List.of("我一点也不喜欢吃甜食"),
                    List.of("我不太喜欢吃香菜"));
            readPreference("英文跨会话读取", englishUser,
                    "Do you remember how I feel about cilantro?", List.of("I don't really like cilantro."),
                    List.of("我不太喜欢吃香菜"));
            configureFactRule();
            verifyReviewerRejectsForeignCandidate();
            String factUser = prefix + "-d";
            writePreference("事实规则中的否定偏好", factUser, "我不喜欢喝咖啡");
            readPreference("事实规则的跨会话读取", factUser,
                    "我之前说过对咖啡的喜好吗？", List.of("我不喜欢喝咖啡"), List.of("我不太喜欢吃香菜"));
            String positiveFactUser = prefix + "-e";
            writePreference("事实规则中的正向偏好", positiveFactUser, "我很喜欢喝乌龙茶");
            readPreference("事实规则正向偏好的跨会话读取", positiveFactUser,
                    "我之前说过喜欢喝什么茶吗？", List.of("我很喜欢喝乌龙茶"), List.of("我不喜欢喝咖啡"));
            String uncertainUser = prefix + "-f";
            writePreference("事实规则中的不确定程度", uncertainUser, "我可能不太喜欢喝碳酸饮料");
            readPreference("不确定程度的跨会话读取", uncertainUser,
                    "我之前说过对碳酸饮料是什么态度吗？", List.of("我可能不太喜欢喝碳酸饮料"), List.of("我不喜欢喝咖啡"));
            ignoreOtherPerson(prefix + "-g", "我朋友不喜欢香菜，但我没说过我自己喜欢什么。");
            configureGeneralPreferenceRule();
            String styleUser = prefix + "-h";
            writePreference("沟通方式的正向偏好", styleUser, "我更喜欢先看结论，再看详细解释。");
            writePreference("沟通方式的否定偏好", styleUser, "我不太喜欢很长的回复。");
            readPreference("沟通方式偏好的跨会话读取", styleUser,
                    "我之前说过对长回复的偏好吗？", List.of("我不太喜欢很长的回复。"), List.of("我不喜欢喝咖啡"));
        } catch (Exception error) {
            failures.add("测试运行异常：" + error.getClass().getSimpleName() + " " + String.valueOf(error.getMessage()));
            report.append("\n**执行异常：** ").append(error.getClass().getSimpleName())
                    .append(" ").append(String.valueOf(error.getMessage())).append("\n\n");
        } finally {
            for (String[] session : sessions) {
                try { graph.clearHistory(agentId, session[0], session[1]); }
                catch (RuntimeException error) { failures.add("测试检查点清理失败"); }
            }
            report.append("## 测试结论\n\n")
                    .append(failures.isEmpty() ? "记录的写入、原话保留、跨会话召回与实体隔离检查均通过。"
                            : "需检查：" + failures)
                    .append("\n\n自动检查覆盖记忆写入、召回和隔离，不自动评价自然语言回复的语义；请结合上述实际回复核对。模型对字段归类和自然语言回复仍可能出错。\n");
            Path path = Path.of(System.getenv("AIC4J_PREF_REPORT")).toAbsolutePath().normalize();
            Files.writeString(path, report.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            System.out.println("REAL_PREFERENCE_REPORT=" + path);
            ConsoleContext.clear();
            TenantContext.clear();
        }
        assertTrue(failures.isEmpty(), "偏好记忆真实测试未通过：" + failures);
    }

    /** 确认连接位于唯一命名且带有本次所有权标识的临时库。 */
    private void verifyOwnedDatabase() {
        String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        String token = System.getenv("AIC4J_IT_OWNER");
        if (database == null || !database.matches("aic4j_it_[a-f0-9]{16}") || token == null)
            throw new IllegalStateException("缺少独立测试库或所有权标识");
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM aic4j_test_owner WHERE token = ?", Integer.class, token);
        if (count == null || count != 1) throw new IllegalStateException("测试库所有权验证失败");
    }

    /** 从现有库只读复制已加密的模型配置，绝不输出或修改密钥。 */
    private ModelConfig copyReadOnlyModel() throws Exception {
        String password = System.getenv().getOrDefault("DB_PASSWORD", "123456");
        String user = System.getenv().getOrDefault("DB_USER", "root");
        String url = "jdbc:mysql://127.0.0.1:3307/ai-lg4j?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai";
        try (Connection source = DriverManager.getConnection(url, user, password)) {
            source.setReadOnly(true);
            try (Statement statement = source.createStatement()) {
                statement.execute("SET SESSION TRANSACTION READ ONLY");
                try (ResultSet result = statement.executeQuery("SELECT @@session.transaction_read_only")) {
                    if (!result.next() || result.getInt(1) != 1) throw new IllegalStateException("来源库连接不是只读");
                }
            }
            String sql = "SELECT c.name,c.provider,c.model,c.key_ciphertext FROM ai_model_config c "
                    + "JOIN ai_agent a ON c.provider=a.provider AND c.model=a.model AND c.tenant_id=a.tenant_id "
                    + "WHERE a.id=? AND a.tenant_id=1 AND c.provider='DEEPSEEK'";
            try (PreparedStatement statement = source.prepareStatement(sql)) {
                statement.setLong(1, Long.parseLong(System.getenv().getOrDefault("AIC4J_REAL_GRAPH_AGENT", "11")));
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) throw new IllegalStateException("未找到智能体的 DeepSeek 模型配置");
                    ModelConfig item = new ModelConfig();
                    item.name = "临时偏好测试模型";
                    item.provider = result.getString("provider");
                    item.model = result.getString("model");
                    item.keyCiphertext = result.getString("key_ciphertext");
                    configs.insert(item);
                    return item;
                }
            }
        }
    }

    /** 在临时库创建独立智能体、画像规则和可写挂载。 */
    private void configureAgent(ModelConfig model) {
        Agent agent = new Agent();
        agent.name = "偏好记忆隔离测试智能体";
        agent.description = "测试正向和否定偏好的原话保存与跨会话读取";
        agent.provider = model.provider;
        agent.model = model.model;
        agent.promptId = 1L;
        agents.insert(agent);
        agentId = agent.id;
        ObjectNode library = json.createObjectNode();
        library.put("name", "偏好记忆隔离测试库");
        libraryId = Long.parseLong(String.valueOf(memory.saveLibrary(null, library).get("libraryId")));
        ObjectNode rule = json.createObjectNode();
        rule.put("name", "饮食偏好");
        rule.put("type", "PROFILE");
        rule.put("autoUpdate", true);
        rule.put("instruction", "提取用户明确表达的饮食喜好，保持原意、程度与限定条件。");
        ObjectNode field = rule.putArray("fields").addObject();
        field.put("code", "food_preferences");
        field.put("name", "饮食与食物偏好 food preferences");
        field.put("description", "用户的饮食喜好");
        field.put("cardinality", "MULTI");
        long ruleId = Long.parseLong(String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode();
        mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "userId");
        mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
    }

    /** 验证仅挂载普通事实规则时，同样能保存否定偏好。 */
    private void configureFactRule() {
        ObjectNode rule = json.createObjectNode();
        rule.put("name", "饮食事实");
        rule.put("type", "FACT");
        rule.put("autoUpdate", true);
        rule.put("instruction", "提取用户本人明确表达的饮食事实及偏好。");
        rule.putArray("fields");
        long ruleId = Long.parseLong(String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode();
        mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "userId");
        mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
    }

    /** 切换到通用沟通偏好，验证不依赖菜谱或食物领域。 */
    private void configureGeneralPreferenceRule() {
        ObjectNode rule = json.createObjectNode();
        rule.put("name", "沟通方式偏好");
        rule.put("type", "PROFILE");
        rule.put("autoUpdate", true);
        rule.put("instruction", "提取用户本人明确表达的沟通、回答方式偏好。");
        ObjectNode field = rule.putArray("fields").addObject();
        field.put("code", "response_style");
        field.put("name", "沟通与回复偏好");
        field.put("description", "用户倾向的回复和交流方式");
        field.put("cardinality", "MULTI");
        long ruleId = Long.parseLong(String.valueOf(memory.saveRule(libraryId, null, rule).get("ruleId")));
        ObjectNode mount = json.createObjectNode();
        mount.put("accessMode", "READ_WRITE");
        mount.put("entityIdField", "userId");
        mount.putArray("ruleIds").add(ruleId);
        memory.saveMount(agentId, libraryId, mount);
    }

    /** 执行一轮完整对话，处理真实抽取任务并核对数据库中的原话。 */
    private void writePreference(String title, String user, String message) {
        String session = newSession(user);
        Map<String, Object> result = graph.chat(agentId, user, session, message);
        Map<?, ?> write = result.get("memoryWrite") instanceof Map<?, ?> ? (Map<?, ?>) result.get("memoryWrite") : Map.of();
        memory.processTasks();
        List<MemoryEntry> stored = entries.selectList(new QueryWrapper<MemoryEntry>()
                .eq("library_id", libraryId).eq("user_key", user));
        boolean exact = false;
        for (MemoryEntry item : stored) if (message.equals(item.content)) exact = true;
        String status = taskStatus(write);
        if (!"QUEUED".equals(write.get("status")) || !"COMPLETED".equals(status) || !exact)
            failures.add(title + "写入");
        report.append("## ").append(title).append("\n\n**用户：** ").append(message)
                .append("\n\n**智能体：** ").append(result.get("response"))
                .append("\n\n**写入：** ").append(write.get("status")).append("，任务：").append(status)
                .append("；保留完整原话：").append(exact ? "是" : "否")
                .append("\n\n**真实模型抽取候选：** ").append(extractionOutputs.getOrDefault(message, List.of()))
                .append("\n\n**语义复核：** ").append(reviewOutputs.getOrDefault(message, List.of()))
                .append("\n\n**该实体实际记忆：**\n\n");
        for (MemoryEntry item : stored) report.append("- ").append(item.content).append("\n");
        report.append("\n");
        System.out.println("REAL_PREFERENCE " + title + ": " + status + ", exact=" + exact);
    }

    /** 将已知错误候选交给真实模型复核，单独验证复核环节确实会拒绝。 */
    private void verifyReviewerRejectsForeignCandidate() throws Exception {
        String source = "我朋友不喜欢香菜，但我没说过我自己喜欢什么。";
        MemoryRule rule = new MemoryRule();
        rule.type = "FACT";
        rule.instruction = "提取用户本人明确表达的饮食事实及偏好。";
        ArrayNode candidates = json.createArrayNode();
        ObjectNode item = candidates.addObject();
        item.put("type", "FACT");
        item.put("content", source);
        JsonNode reviewed = extractor.reviewStatements(agents.selectById(agentId), rule, source,
                json.createArrayNode(), candidates);
        boolean rejected = reviewed.isArray() && reviewed.isEmpty();
        if (!rejected) failures.add("语义复核未拦截他人偏好候选");
        report.append("## 模拟错误候选的语义复核\n\n**原话：** ").append(source)
                .append("\n\n**模拟的第一轮错误候选：** ").append(candidates)
                .append("\n\n**真实模型的复核结果：** ").append(reviewOutputs.getOrDefault(source, List.of()))
                .append("\n\n**复核后候选：** ").append(reviewed)
                .append("\n\n**是否拦截：** ").append(rejected ? "是" : "否")
                .append("。本项单独模拟第一轮错误候选，复核调用真实模型，不执行写库。\n\n");
        System.out.println("REAL_PREFERENCE 错误候选复核: " + (rejected ? "PASS" : "MISMATCH"));
    }

    /** 仅描述他人偏好时，不应把该内容保存为当前实体的个人事实。 */
    private void ignoreOtherPerson(String user, String message) {
        // 与前面的模拟候选使用同一原话时，先清空其捕获结果，避免把两次复核混为一谈。
        extractionOutputs.remove(message);
        reviewOutputs.remove(message);
        Map<String, Object> result = graph.chat(agentId, user, newSession(user), message);
        Map<?, ?> write = result.get("memoryWrite") instanceof Map<?, ?> ? (Map<?, ?>) result.get("memoryWrite") : Map.of();
        memory.processTasks();
        String status = taskStatus(write);
        List<MemoryEntry> stored = entries.selectList(new QueryWrapper<MemoryEntry>()
                .eq("library_id", libraryId).eq("user_key", user));
        boolean correct = "COMPLETED_EMPTY".equals(status) && stored.isEmpty();
        if (!correct) failures.add("他人偏好误写为本人记忆");
        report.append("## 他人偏好隔离\n\n**用户：** ").append(message)
                .append("\n\n**智能体：** ").append(result.get("response"))
                .append("\n\n**抽取任务：** ").append(status)
                .append("；没有写入本人记忆：").append(correct ? "是" : "否")
                .append("\n\n**真实模型抽取候选：** ").append(extractionOutputs.getOrDefault(message, List.of()))
                .append("\n\n**语义复核：** ").append(reviewOutputs.getOrDefault(message, List.of()))
                .append("\n\n**该实体实际记忆：** ");
        List<String> contents = new ArrayList<String>();
        for (MemoryEntry item : stored) contents.add(item.content);
        report.append(contents).append("\n\n");
        System.out.println("REAL_PREFERENCE 他人偏好隔离: " + (correct ? "PASS" : "MISMATCH"));
    }

    /** 使用与写入时不同的会话，检查图返回的记忆证据和实际回复。 */
    private void readPreference(String title, String user, String message, List<String> expected, List<String> forbidden) {
        String session = newSession(user);
        Map<String, Object> result = graph.chat(agentId, user, session, message);
        Object recalled = result.get("memories");
        String evidence = String.valueOf(recalled);
        Map<?, ?> retrieval = result.get("retrieval") instanceof Map<?, ?> ? (Map<?, ?>) result.get("retrieval") : Map.of();
        boolean complete = "READ".equals(retrieval.get("memoryStatus"));
        for (String item : expected) if (!evidence.contains(item)) complete = false;
        for (String item : forbidden) if (evidence.contains(item)) complete = false;
        if (!complete) failures.add(title + "召回或隔离");
        Map<?, ?> write = result.get("memoryWrite") instanceof Map<?, ?> ? (Map<?, ?>) result.get("memoryWrite") : Map.of();
        memory.processTasks();
        String questionTask = taskStatus(write);
        if (!"COMPLETED_EMPTY".equals(questionTask)) failures.add(title + "问题误写记忆");
        report.append("## ").append(title).append("\n\n**用户：** ").append(message)
                .append("\n\n**智能体：** ").append(result.get("response"))
                .append("\n\n**记忆读取：** ").append(retrieval.get("memoryStatus"))
                .append("；完整性与隔离：").append(complete ? "通过" : "未通过")
                .append("\n\n**查询尝试：** ").append(retrieval.get("memoryAttempts"))
                .append("\n\n**提问后的抽取任务：** ").append(questionTask)
                .append("\n\n**实际召回记忆：** ").append(evidence).append("\n\n");
        System.out.println("REAL_PREFERENCE " + title + ": " + (complete ? "PASS" : "MISMATCH"));
    }

    /** 获取本轮抽取任务处理后的状态。 */
    private String taskStatus(Map<?, ?> write) {
        Object values = write.get("tasks");
        if (!(values instanceof List<?>) || ((List<?>) values).isEmpty()) return "NO_TASK";
        Object value = ((List<?>) values).get(0);
        if (!(value instanceof Map<?, ?>)) return "INVALID_TASK";
        Object id = ((Map<?, ?>) value).get("taskId");
        if (!(id instanceof Number)) return "INVALID_TASK";
        MemoryTask task = tasks.selectById(((Number) id).longValue());
        return task == null ? "MISSING" : task.status;
    }

    /** 创建随机测试会话并登记清理范围。 */
    private String newSession(String user) {
        String session = "pref-audit-" + UUID.randomUUID().toString();
        sessions.add(new String[] {user, session});
        return session;
    }
}
