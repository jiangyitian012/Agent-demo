package com.aic4j.service.impl.skill;

import com.aic4j.service.impl.access.PermissionServiceImpl;
import com.aic4j.service.impl.conversation.GraphFixtureCleanup;

import static org.junit.jupiter.api.Assertions.*;
import com.aic4j.entity.AccessKey;
import com.aic4j.entity.Agent;
import com.aic4j.entity.Tenant;
import com.aic4j.entity.TenantPermissionGrant;
import com.aic4j.entity.RbacInitialization;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.mapper.TenantPermissionGrantMapper;
import com.aic4j.mapper.RbacInitializationMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.aic4j.security.TenantContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.GraphService;
import com.aic4j.service.SkillRuntimeService;
import com.aic4j.service.SkillService;
import com.aic4j.service.SkillEvaluationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

/** 仅允许在独立、随机命名的临时数据库中运行，覆盖租户和第三方权限边界。 */
@EnabledIfEnvironmentVariable(named="AIC4J_IT_DB", matches="jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class SkillIsolationIntegrationTest extends GraphFixtureCleanup {
    @Autowired private SkillService skills;
    @Autowired private SkillRuntimeService runtime;
    @Autowired private SkillEvaluationService evaluation;
    @Autowired private GraphService graph;
    @Autowired private AgentMapper agents;
    @Autowired private TenantMapper tenants;
    @Autowired private AccessKeyMapper accessKeys;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TenantPermissionGrantMapper grants;
    @Autowired private RbacInitializationMapper rbac;
    @Autowired private PermissionServiceImpl permissions;

    /**
     * 每个测试开始时设置默认测试租户上下文。
     */
    @BeforeEach void tenant() { TenantContext.set(1); }
    /**
     * 每个测试结束后清除租户与管理端身份上下文。
     */
    @AfterEach void clear() { TenantContext.clear(); ConsoleContext.clear(); }

    /** Markdown 单文件导入应创建草稿，同时沿用元数据和文件类型校验。 */
    @Test void importsMarkdownFileAsDraft() {
        String code = "markdown-" + UUID.randomUUID().toString().substring(0, 8);
        String markdown = "---\nname: " + code + "\ndescription: 验证单文件导入\n---\n# 步骤\n读取授权知识并回答。";
        MockMultipartFile file = new MockMultipartFile("file", "SKILL.MD", "text/markdown", markdown.getBytes(StandardCharsets.UTF_8));
        Map<String, Object> result = skills.importPackage(file);
        Map<?, ?> skill = (Map<?, ?>) result.get("skill");
        Map<?, ?> version = (Map<?, ?>) result.get("version");
        assertEquals(code, skill.get("code"));
        assertEquals("1.0.0", version.get("versionNo"));
        assertEquals("DRAFT", version.get("status"));
        final MockMultipartFile invalid = new MockMultipartFile("file", "bad.md", "text/markdown", "普通文档".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 导入缺少技能元数据的 Markdown，验证格式校验会拒绝。
         */
        public void execute() { skills.importPackage(invalid); } });
        final MockMultipartFile pdf = new MockMultipartFile("file", "guide.pdf", "application/pdf", new byte[] {1, 2, 3});
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 尝试导入 PDF 文件，验证导入接口拒绝不支持的扩展名。
         */
        public void execute() { skills.importPackage(pdf); } });
    }

    /** 确保增加单文件导入后，原有 ZIP 技能包及其资源仍可导入。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    @Test void importsZipPackageWithResource() throws Exception {
        String code = "zip-" + UUID.randomUUID().toString().substring(0, 8);
        String markdown = "---\nname: " + code + "\ndescription: 验证技能包导入\n---\n# 步骤\n读取参考资料。";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("SKILL.md")); zip.write(markdown.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("references/guide.txt")); zip.write("参考资料".getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
        }
        MockMultipartFile file = new MockMultipartFile("file", "skill.zip", "application/zip", output.toByteArray());
        Map<String, Object> result = skills.importPackage(file);
        Map<?, ?> skill = (Map<?, ?>) result.get("skill"); Map<?, ?> version = (Map<?, ?>) result.get("version");
        long skillId = ((Number) skill.get("id")).longValue(); long versionId = ((Number) version.get("id")).longValue();
        assertEquals("DRAFT", version.get("status"));
        assertEquals(1, skills.assets(skillId, versionId).size());
    }

    /**
     * 验证技能挂载、接入授权撤销和图执行之间的权限隔离。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void bindingScopeRevocationAndGraphExecutionAreIsolated() throws Exception {
        Agent agent = new Agent(); agent.name = "技能测试智能体"; agent.provider = "DEMO"; agent.model = "demo"; agents.insert(agent);
        String code = "test-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> skill = skills.create(json.valueToTree(Map.of("code", code, "name", "文档测试", "description", "用于测试文档总结")));
        final long skillId = ((Number) skill.get("id")).longValue();
        String markdown = "---\nname: " + code + "\ndescription: 总结授权文档\n---\n# 步骤\n总结文档。";
        Map<String, Object> version = skills.createVersion(skillId, json.valueToTree(Map.of("versionNo", "1.0.0", "markdown", markdown,
                "triggers", List.of("总结"), "knowledgeMode", "INHERIT", "memoryMode", "INHERIT")));
        final long versionId = ((Number) version.get("id")).longValue();
        skills.uploadAsset(skillId, versionId, "references/guide.md", new MockMultipartFile("file", "guide.md", "text/plain", "测试资料".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 在提交审核之前直接发布版本，验证状态流转限制。
         */
        public void execute() { skills.publish(skillId, versionId); } });
        skills.submit(skillId, versionId); skills.publish(skillId, versionId);
        assertEquals(2, skills.reviews(skillId, versionId).size());
        Map<String, Object> cloned = skills.createVersion(skillId, json.valueToTree(Map.of("versionNo", "1.0.1", "markdown", markdown, "cloneFromVersionId", versionId)));
        assertEquals(1, skills.assets(skillId, ((Number) cloned.get("id")).longValue()).size());
        skills.saveBinding(agent.id, null, json.valueToTree(Map.of("skillId", skillId, "versionId", versionId, "triggerMode", "AUTO")));
        AccessKey key = new AccessKey(); key.tenantId = 1L; key.agentId = agent.id; key.name = "测试凭据";
        key.prefix = "test"; key.tokenHash = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        key.enabled = true; key.createdAt = LocalDateTime.now(); accessKeys.insert(key);
        final long agentId = agent.id, keyId = key.id;
        assertThrows(SecurityException.class, new Executable()
        {
        /**
         * 第三方凭据尚未获技能授权时尝试选择该技能，验证访问被拒绝。
         */
        public void execute() {
            runtime.select(agentId, keyId, "subject-a", "总结", code, "1.0.0", "DEMO", "demo");
        } });
        skills.setAccessSkills(keyId, json.valueToTree(Map.of("skillIds", List.of(skillId))));
        Map<String, Object> selected = runtime.select(agentId, keyId, "subject-a", "总结", code, "1.0.0", "DEMO", "demo");
        long runId = ((Number) selected.get("runId")).longValue();
        assertEquals("测试资料", runtime.readResource(runId, agentId, "references/guide.md"));
        Map<String, Object> result = graph.chatExternal(agentId, "subject-a", UUID.randomUUID().toString(), "总结", Map.of(), "user-a",
                keyId, code, "1.0.0", Map.of(), false);
        trackGraph(agentId, result);
        assertEquals(code, ((Map<?, ?>) result.get("skill")).get("code"));
        assertFalse(((Map<?, ?>) result.get("skill")).containsKey("markdown"));
        Map<String, Object> testCase = skills.saveCase(skillId, null, json.valueToTree(Map.of("name", "基础评估", "inputText", "总结", "expectedText", "演示模式")));
        ConsoleContext.set(new ConsoleIdentity(1L, 1L, 1L, "test", "TENANT_ADMIN", false, "test", "test"));
        Map<String, Object> evaluated = evaluation.run(skillId, ((Number) testCase.get("id")).longValue(), json.valueToTree(Map.of("agentId", agentId, "userId", "user-a")));
        if (evaluated.get("result") instanceof Map<?, ?> detail) trackGraph(agentId, detail);
        assertEquals("PASS", evaluated.get("status"));
        skills.setAccessSkills(keyId, json.valueToTree(Map.of("skillIds", List.of())));
        assertThrows(SecurityException.class, new Executable()
        {
        /**
         * 撤销凭据的技能授权后再次检查运行权限，验证授权即时失效。
         */
        public void execute() { runtime.authorize(runId, agentId); } });
        Tenant other = new Tenant(); other.code = "test-tenant-" + UUID.randomUUID().toString().substring(0, 8);
        other.name = "隔离租户"; other.enabled = true; other.createdAt = LocalDateTime.now(); tenants.insert(other);
        TenantContext.set(other.id);
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 切换到另一租户后查询原租户的技能版本，验证租户隔离。
         */
        public void execute() { skills.versions(skillId); } });
    }

    /**
     * 验证技能库数据库表和字段均存在中文说明。
     */
    @Test void skillTablesAndColumnsHaveChineseComments() {
        Integer tables = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() "
                + "AND TABLE_NAME IN ('aic4j_skill','aic4j_skill_version','aic4j_skill_asset','aic4j_agent_skill',"
                + "'aic4j_skill_run','aic4j_skill_test_case','aic4j_access_skill_scope','aic4j_skill_permission_init','aic4j_skill_review','aic4j_skill_evaluation')", Integer.class);
        assertEquals(10, tables);
        Integer missing = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                + "AND TABLE_NAME IN ('aic4j_skill','aic4j_skill_version','aic4j_skill_asset','aic4j_agent_skill',"
                + "'aic4j_skill_run','aic4j_skill_test_case','aic4j_access_skill_scope','aic4j_skill_permission_init','aic4j_skill_review','aic4j_skill_evaluation') "
                + "AND (COLUMN_COMMENT='' OR COLUMN_COMMENT IS NULL)", Integer.class);
        assertEquals(0, missing);
        Integer missingTables = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() "
                + "AND TABLE_NAME IN ('aic4j_skill','aic4j_skill_version','aic4j_skill_asset','aic4j_agent_skill',"
                + "'aic4j_skill_run','aic4j_skill_test_case','aic4j_access_skill_scope','aic4j_skill_permission_init','aic4j_skill_review','aic4j_skill_evaluation') AND TABLE_COMMENT=''", Integer.class);
        assertEquals(0, missingTables);
    }

    /**
     * 验证历史租户技能权限只初始化迁移一次。
     */
    @Test void legacyTenantPermissionsMigrateOnlyOnce() {
        Tenant legacy = new Tenant(); legacy.code = "legacy-" + UUID.randomUUID().toString().substring(0, 8);
        legacy.name = "旧租户"; legacy.enabled = true; legacy.createdAt = LocalDateTime.now(); tenants.insert(legacy);
        RbacInitialization old = new RbacInitialization(); old.id = legacy.id; old.completedAt = LocalDateTime.now(); rbac.insert(old);
        TenantContext.set(legacy.id);
        for (String code : List.of("menu.tenant.agents", "tenant.agents.read", "tenant.agents.write", "tenant.graph.run")) {
            TenantPermissionGrant grant = new TenantPermissionGrant(); grant.tenantId = legacy.id; grant.permissionCode = code; grants.insert(grant);
        }
        permissions.initialize();
        assertEquals(1, grants.selectCount(new QueryWrapper<TenantPermissionGrant>().eq("permission_code", "tenant.skills.publish")));
        grants.delete(new QueryWrapper<TenantPermissionGrant>().eq("permission_code", "tenant.skills.publish"));
        permissions.initialize();
        assertEquals(0, grants.selectCount(new QueryWrapper<TenantPermissionGrant>().eq("permission_code", "tenant.skills.publish")));
    }
}
