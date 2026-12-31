package com.aic4j.security;

import static org.junit.jupiter.api.Assertions.*;
import com.aic4j.controller.open.OpenMemoryController;
import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.service.AccessKeyService;
import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.MemoryMigrationService;
import com.aic4j.service.ModelService;
import com.aic4j.service.RetrievalModelService;
import com.aic4j.service.TenantManagementService;
import com.aic4j.service.PermissionService;
import com.aic4j.service.UserTokenService;
import com.aic4j.service.ConsoleAccessDeniedException;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;

/** 只允许随机隔离库，验证行级隔离、会话撤销和历史记忆迁移。 */
@EnabledIfEnvironmentVariable(named = "AIC4J_IT_DB",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class TenantIsolationIntegrationTest {
    @Autowired private TenantMapper tenants;
    @Autowired private PromptMapper prompts;
    @Autowired private MemoryLibraryMapper libraries;
    @Autowired private MemoryRuleMapper rules;
    @Autowired private MemoryEntryMapper entries;
    @Autowired private MemoryDetailMapper details;
    @Autowired private MemoryHistoryMapper histories;
    @Autowired private AgentMapper agents;
    @Autowired private MemoryMountMapper mounts;
    @Autowired private MemoryMigrationService migration;
    @Autowired private AccessKeyService keys;
    @Autowired private UserTokenService userTokens;
    @Autowired private ConsoleAuthService auth;
    @Autowired private TenantManagementService management;
    @Autowired private PermissionService permissions;
    @Autowired private OpenMemoryController external;
    @Autowired private ObjectMapper json;
    @MockBean private ModelService models;
    @MockBean private RetrievalModelService retrieval;
    @MockBean private TaskScheduler scheduler;

    /**
     * 创建或保存租户Isolation Integration测试操作，并返回操作结果。
     */
    @BeforeEach void begin() {
        TenantContext.set(0);
        ConsoleContext.set(new ConsoleIdentity(1, 0, 0, "admin", "PLATFORM_ADMIN", false, "", ""));
    }
    /**
     * 删除或清理租户Isolation Integration测试操作。
     */
    @AfterEach void clear() { TenantContext.clear(); ConsoleContext.clear(); }

    /**
     * 验证资源读写只作用于当前租户。
     */
    @Test void resourceReadsAndWritesAreRestrictedByTenant() {
        long destination = newTenant();
        TenantContext.set(1);
        Prompt item = new Prompt(); item.name = "原租户提示词"; item.content = "原内容"; prompts.insert(item);
        TenantContext.set(destination);
        assertNull(prompts.selectById(item.id));
        Prompt attack = new Prompt(); attack.id = item.id; attack.name = "越权修改"; attack.content = "其他内容";
        assertEquals(0, prompts.updateById(attack));
        assertEquals(0L, prompts.selectCount(new QueryWrapper<Prompt>().eq("id", item.id)));
        TenantContext.set(1);
        assertEquals("原内容", prompts.selectById(item.id).content);
    }

    /**
     * 验证修改密码或停用租户后旧会话不再有效。
     */
    @Test void passwordChangeAndTenantDisableInvalidateSessions() {
        String code = "t" + UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> created = management.createTenant(code, "验证租户", "tenantadmin", "Temporary-Pass-2026");
        long id = ((Number) created.get("id")).longValue();
        ConsoleAuthService.LoginResult first = auth.login(code, "tenantadmin", "Temporary-Pass-2026");
        assertNotNull(first); assertTrue(first.identity().mustChangePassword());
        auth.changePassword(first.identity(), "Temporary-Pass-2026", "Changed-Password-2026");
        assertNull(auth.authenticate(first.token()));
        ConsoleAuthService.LoginResult second = auth.login(code, "tenantadmin", "Changed-Password-2026");
        assertNotNull(second); assertEquals(id, second.identity().workspaceTenantId());
        management.setTenantEnabled(id, false);
        assertNull(auth.authenticate(second.token()));
    }

    /**
     * 验证自定义角色受租户边界约束，权限撤销对已有身份立即生效。
     */
    @Test void customRolesRespectTenantBoundariesAndRevocationAppliesToExistingIdentity() {
        ConsoleIdentity platform = ConsoleContext.require();
        String code = "t" + UUID.randomUUID().toString().replace("-", "");
        long tenant = ((Number) management.createTenant(code, "权限租户", "tenantadmin", "Temporary-Pass-2026").get("id")).longValue();
        ConsoleIdentity admin = auth.login(code, "tenantadmin", "Temporary-Pass-2026", "TENANT_ADMIN").identity();
        assertThrows(ConsoleAccessDeniedException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { auth.selectWorkspace(platform, tenant); }
        });
        TenantContext.set(tenant); ConsoleContext.set(admin);
        long role = ((Number) permissions.createRole(new PermissionService.RoleInput("只读提示词", "测试")).get("id")).longValue();
        permissions.setRolePermissions(role, List.of("menu.tenant.prompts", "tenant.prompts.read"));
        long memberId = ((Number) management.createMember("member", "Temporary-Pass-2026", "TENANT_MEMBER").get("id")).longValue();
        permissions.setUserRoles(memberId, List.of(role));
        ConsoleIdentity member = auth.login(code, "member", "Temporary-Pass-2026", "TENANT_MEMBER").identity();
        assertTrue(permissions.effective(member).contains("tenant.prompts.read"));
        assertFalse(permissions.effective(member).contains("tenant.prompts.write"));
        String otherCode = "t" + UUID.randomUUID().toString().replace("-", "");
        TenantContext.set(0); ConsoleContext.set(platform);
        long otherTenant = ((Number) management.createTenant(otherCode, "其他租户", "tenantadmin", "Temporary-Pass-2026").get("id")).longValue();
        ConsoleIdentity otherAdmin = auth.login(otherCode, "tenantadmin", "Temporary-Pass-2026", "TENANT_ADMIN").identity();
        TenantContext.set(otherTenant); ConsoleContext.set(otherAdmin);
        long otherMember = ((Number) management.createMember("other", "Temporary-Pass-2026", "TENANT_MEMBER").get("id")).longValue();
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { permissions.setUserRoles(otherMember, List.of(role)); }
        });
        TenantContext.set(tenant); ConsoleContext.set(admin);
        permissions.setRolePermissions(role, List.of());
        assertFalse(permissions.effective(member).contains("tenant.prompts.read"));
    }

    /**
     * 验证历史记忆迁移会复制历史，并限定只有选定实体能读取目标记忆。
     */
    @Test void migrationCopiesHistoryAndMakesOnlyTheChosenSubjectReadable() {
        long destination = newTenant();
        TenantContext.set(1);
        MemoryLibrary sourceLibrary = library("原库");
        MemoryRule sourceRule = rule(sourceLibrary.id, "原规则");
        MemoryEntry source = new MemoryEntry(); source.libraryId = sourceLibrary.id;
        source.userKey = "legacy-user"; source.content = "我喜欢绿茶"; entries.insert(source);
        MemoryDetail detail = new MemoryDetail(); detail.id = source.id; detail.ruleId = sourceRule.id;
        detail.type = "FACT"; detail.status = "ACTIVE"; detail.eventState = "UNKNOWN";
        detail.capturedAt = LocalDateTime.now(); details.insert(detail);
        MemoryHistory history = new MemoryHistory(); history.libraryId = sourceLibrary.id; history.entryId = source.id;
        history.operation = "UPDATE"; history.previousContent = "我喜欢红茶"; history.createdAt = LocalDateTime.now(); histories.insert(history);

        TenantContext.set(destination);
        MemoryLibrary targetLibrary = library("目标库");
        MemoryRule targetRule = rule(targetLibrary.id, "目标规则");
        Agent agent = new Agent(); agent.name = "迁移智能体"; agent.provider = "DEMO"; agent.model = "local-demo"; agents.insert(agent);
        MemoryMount mount = new MemoryMount(); mount.agentId = agent.id; mount.libraryId = targetLibrary.id;
        mount.accessMode = "READ_WRITE"; mount.entityIdField = "userId"; mount.ruleIdsJson = "[" + targetRule.id + "]"; mounts.insert(mount);
        Map<String, Object> selectedKey = keys.create("目标接入方", agent.id);
        Map<String, Object> otherKey = keys.create("其他接入方", agent.id);
        long selectedKeyId = ((Number) selectedKey.get("id")).longValue();

        TenantContext.set(0);
        MemoryMigrationService.Plan draft = new MemoryMigrationService.Plan(source.id, destination, targetLibrary.id,
                targetRule.id, selectedKeyId, "user-1", null);
        Map<String, Object> preview = migration.preview(draft);
        assertEquals(1, preview.get("historyCount"));
        MemoryMigrationService.Plan plan = new MemoryMigrationService.Plan(source.id, destination, targetLibrary.id,
                targetRule.id, selectedKeyId, "user-1", String.valueOf(preview.get("fingerprint")));
        Map<String, Object> migrated = migration.migrate(plan);
        assertEquals(false, migrated.get("alreadyMigrated"));
        assertEquals(true, migration.migrate(plan).get("alreadyMigrated"));
        long targetEntry = ((Number) migrated.get("targetEntryId")).longValue();
        TenantContext.set(1); assertEquals("我喜欢绿茶", entries.selectById(source.id).content);
        TenantContext.set(destination); assertEquals(1, histories.selectCount(new QueryWrapper<MemoryHistory>().eq("entry_id", targetEntry)));
        ObjectNode subject = json.createObjectNode(); subject.put("entityId", "user-1");
        String selectedUser = "Bearer " + userTokens.issue("Bearer " + selectedKey.get("token"), agent.id, "user-1", 900).get("accessToken");
        String otherUser = "Bearer " + userTokens.issue("Bearer " + otherKey.get("token"), agent.id, "user-1", 900).get("accessToken");
        assertEquals(1, ((List<?>) external.search(agent.id, targetLibrary.id, selectedUser, subject).get("items")).size());
        assertEquals(0, ((List<?>) external.search(agent.id, targetLibrary.id, otherUser, subject).get("items")).size());
    }

    /**
     * 使用同一用户和同一记忆范围分别签发令牌，轮换其中一把密钥仅影响它签发的令牌。
     * 再停用租户，确认认证不会采用上次请求的授权或提前设置线程租户。
     */
    @Test
    void authorizationIsRecheckedForEachCredentialAndTenant() {
        long tenant = newTenant();
        TenantContext.set(tenant);
        Agent agent = new Agent();
        agent.name = "认证回归";
        agent.provider = "DEMO";
        agent.model = "local-demo";
        agents.insert(agent);
        Map<String, Object> first = keys.create("原凭据", agent.id);
        long key = ((Number) first.get("id")).longValue();
        Map<String, Object> second = keys.create("共享实体的凭据", agent.id, key);
        String one = "Bearer " + userTokens.issue("Bearer " + first.get("token"), agent.id, "同名用户", 900).get("accessToken");
        String two = "Bearer " + userTokens.issue("Bearer " + second.get("token"), agent.id, "同名用户", 900).get("accessToken");
        UserTokenService.Identity prior = userTokens.authenticate(one, agent.id);
        UserTokenService.Identity shared = userTokens.authenticate(two, agent.id);
        assertEquals(prior.subjectId(), shared.subjectId());
        assertNotEquals(prior.accessKeyId(), shared.accessKeyId());
        keys.rotate(key);
        rejectToken(one, agent.id);
        assertEquals(shared, userTokens.authenticate(two, agent.id));

        // 即使凭据和令牌未过期，业务租户停用也应立即生效。
        Tenant disabled = tenants.selectById(tenant);
        disabled.enabled = false;
        tenants.updateById(disabled);
        rejectToken(two, agent.id);
    }

    /**
     * 模拟新 HTTP 请求进入时的空上下文。认证失败后不得残留可操作的租户。
     *
     * @param bearer 临时用户令牌
     * @param agentId 请求的智能体
     */
    private void rejectToken(String bearer, long agentId) {
        TenantContext.clear();
        try {
            userTokens.authenticate(bearer, agentId);
            fail("失效的访问权限不应通过认证");
        } catch (SecurityException expected) {
            assertNull(TenantContext.optional(), "拒绝后不应建立租户范围");
        }
    }

    /**
     * 处理new租户相关数据，并返回处理结果。
     * @return 返回转换或统计得到的数值。
     */
    private long newTenant() {
        Tenant item = new Tenant(); item.code = "t" + UUID.randomUUID().toString().replace("-", "");
        item.name = "隔离测试"; item.enabled = true; item.createdAt = LocalDateTime.now(); tenants.insert(item); return item.id;
    }
    /**
     * 处理库相关数据，并返回处理结果。
     * @param name 对象名称。
     * @return 返回本次处理得到的库对象或结果。
     */
    private MemoryLibrary library(String name) {
        MemoryLibrary item = new MemoryLibrary(); item.name = name; item.description = "测试"; libraries.insert(item); return item;
    }
    /**
     * 处理规则相关数据，并返回处理结果。
     * @param libraryId 记忆库或知识库标识。
     * @param name 对象名称。
     * @return 返回本次处理得到的规则对象或结果。
     */
    private MemoryRule rule(long libraryId, String name) {
        MemoryRule item = new MemoryRule(); item.libraryId = libraryId; item.name = name; item.type = "FACT";
        item.autoUpdate = true; item.extractionMode = "INSTRUCTION"; item.fieldsJson = "[]";
        item.createdAt = LocalDateTime.now(); item.updatedAt = item.createdAt; rules.insert(item); return item;
    }
}
