package com.aic4j.service.impl.tool;

import com.aic4j.service.impl.access.AccessRateLimiter;
import com.aic4j.service.impl.conversation.TurnReceipts;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.*;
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
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.annotation.Transactional;

/**
 * 仅在临时测试库验证 MySQL 事务、租户行过滤、密钥和接入权限。
 * 每个用例最终回滚，不调用实际模型或外部工具。
 */
@EnabledIfEnvironmentVariable(named="AIC4J_IT_DB", matches="jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
@Transactional
class ToolCenterIntegrationTest {
    @Autowired private AgentMapper agents;
    @Autowired private AgentPluginMapper plugins;
    @Autowired private AccessKeyMapper keys;
    @Autowired private AccessKeyScopeMapper identities;
    @Autowired private ToolServerService center;
    @Autowired private ToolServerMapper servers;
    @Autowired private AgentPluginService mounted;
    @Autowired private ToolDirectory directory;
    @Autowired private ModelConfigService configs;
    @Autowired private com.aic4j.service.ToolModelService media;
    @Autowired private CatalogService catalog;
    @Autowired private TurnReceipts receipts;
    @Autowired private ModelService models;
    @Autowired private ModelConfigMapper storedModels;
    @Autowired private ObjectMapper json;
    @Autowired private org.redisson.api.RedissonClient redis;
    @MockBean private TaskScheduler scheduler;
    private final Agent agent = new Agent();
    private final ConsoleIdentity admin = new ConsoleIdentity(9, 1, 1, "test", "TENANT_ADMIN", false, "test", "test");

    /** 创建不绑定业务数据的临时智能体。 */
    @BeforeEach void setup() {
        TenantContext.set(1L);
        ConsoleContext.set(admin);
        agent.name = "工具隔离-" + UUID.randomUUID();
        agent.provider = "DEMO";
        agent.model = "demo";
        agents.insert(agent);
    }

    /** 清理认证上下文，避免污染后续用例。 */
    @AfterEach void clear() { TenantContext.clear(); ConsoleContext.clear(); }

    /**
     * 模拟两个后端实例使用相同计数器。单个凭据超限不会消费租户余量，
     * 租户超限不会污染另一租户，也不会为被拒绝的新凭据分配计数器。
     */
    @Test void distributedBudget() {
        String name = "test_" + UUID.randomUUID();
        String local = "aic4j:rate:{" + name + ":1}:";
        String other = "aic4j:rate:{" + name + ":2}:";
        AccessRateLimiter one = new AccessRateLimiter(redis, 3, 2, name);
        AccessRateLimiter two = new AccessRateLimiter(redis, 3, 2, name);
        try {
            one.acquire(1);
            two.acquire(1);
            AccessRateLimitException busy = assertThrows(AccessRateLimitException.class, new Executable() {
                @Override public void execute() { one.acquire(1); }
            });
            assertTrue(busy.retryAfter() > 0 && busy.retryAfter() <= 60);
            two.acquire(2);
            assertThrows(AccessRateLimitException.class, new Executable() {
                @Override public void execute() { two.acquire(3); }
            });
            assertFalse(redis.getBucket(local + "key:3").isExists());
            long expires = redis.getBucket(local + "all").remainTimeToLive();
            assertTrue(expires > 0 && expires <= 60000);
            TenantContext.set(2L);
            one.acquire(1);
        } finally {
            TenantContext.set(1L);
            // 只清理此用例生成的随机命名空间和明确使用的键，其他测试数据保持原样。
            redis.getKeys().delete(local + "all", local + "key:1", local + "key:2", local + "key:3");
            redis.getKeys().delete(other + "all", other + "key:1");
        }
    }

    /** 用一次查询得到完整版本。换密钥后原图状态不能再请求厂商，旧配置仍支持默认直连。 */
    @Test void modelSnapshotStaysInOneTenantAndOneVersion() {
        String model = "changing-" + UUID.randomUUID();
        long id = (Long) configs.save(null, new ModelConfigService.Input("初始", "OPENAI", model, "fixture-only")).get("id");
        ModelConfig first = storedModels.findByProviderAndModel("OPENAI", model);
        assertEquals(id, first.route.id);
        assertEquals(1L, first.route.tenantId);
        assertEquals("SPRING_AI", first.route.engine);
        assertFalse(json.valueToTree(first).has("route"));
        assertFalse(json.valueToTree(first).has("keyCiphertext"));
        try (com.aic4j.model.ModelCallContext context = com.aic4j.model.ModelCallContext.open(null, null, null, false)) {
            com.aic4j.model.ModelCallContext.bindModelVersion(receipts.modelVersion(first));
            // 新版本同时停用。即使版本比较回归，本测试也不应向任何实际厂商发请求。
            configs.save(id, new ModelConfigService.Input("换密钥", "OPENAI", model, "rotated-fixture",
                    null, null, false, null, null, false));
            assertThrows(MemoryConflictException.class, new Executable() {
                @Override public void execute() { models.chat("OPENAI", model, "规则", "不能发出请求"); }
            });
        }
        TenantContext.set(99999L);
        assertNull(storedModels.findByProviderAndModel("OPENAI", model));
        assertTrue(storedModels.listWithRoutes().isEmpty());
    }

    /**
     * 多模态接口只允许复用本租户启用的官方对话凭据。
     * 凭据与路由同一次查询，停用后、换地址后或换租户后都应拒绝。
     */
    @Test void multimodalCopyChecksCurrentEndpointAndTenant() {
        String model = "synthetic-" + UUID.randomUUID();
        long id = (Long) configs.save(null,
                new ModelConfigService.Input("测试", "DEEPSEEK", model, "test-fixture")).get("id");
        ObjectNode body = json.createObjectNode().put("provider", "DEEPSEEK").put("capability", "TTS")
                .put("name", "测试语音").put("chatConfigId", id);
        assertTrue(Boolean.TRUE.equals(media.save(null, body).get("keyConfigured")));
        Executable copy = new Executable() {
            @Override public void execute() { media.save(null, body); }
        };
        configs.save(id, new ModelConfigService.Input("测试", "DEEPSEEK", model, "",
                null, null, false, null, null, false));
        assertThrows(IllegalArgumentException.class, copy);
        configs.save(id, new ModelConfigService.Input("测试", "DEEPSEEK", model, "new-fixture",
                "https://api.deepseek.com/custom", null, true, null, null, false));
        assertThrows(IllegalArgumentException.class, copy);
        TenantContext.set(99999L);
        assertNull(storedModels.findWithRoute(id));
        assertThrows(IllegalArgumentException.class, copy);
    }

    /** 仅允许选择本租户精确登记的可用模型，客户端直接构造保存请求也不能绕过校验。 */
    @Test void requireUsableBinding() {
        String model = "fixture-" + UUID.randomUUID();
        ObjectNode edit = json.createObjectNode().put("provider", "OPENAI").put("model", model).put("name", agent.name);
        Executable binding = new Executable() {
            @Override public void execute() { catalog.save("agents", agent.id, edit); }
        };
        assertThrows(IllegalArgumentException.class, binding);
        long id = (Long) configs.save(null, new ModelConfigService.Input("测试", "OPENAI", model, "")).get("id");
        assertThrows(IllegalArgumentException.class, binding);
        configs.save(id, new ModelConfigService.Input("测试", "OPENAI", model, "fixture-only"));
        edit.put("model", model.toUpperCase(java.util.Locale.ROOT));
        assertThrows(IllegalArgumentException.class, binding);
        edit.put("model", model);
        catalog.save("agents", agent.id, edit);
        assertEquals(model, agents.selectById(agent.id).model);
        configs.save(id, new ModelConfigService.Input("测试", "OPENAI", model, "", null, null, false, null, null, false));
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { catalog.save("agents", null, edit); }
        });
        // 历史绑定存在时允许单独修改描述，运行阶段仍会阻止调用被停用的模型。
        edit.put("description", "保留原绑定");
        catalog.save("agents", agent.id, edit);
        assertEquals("保留原绑定", agents.selectById(agent.id).description);
    }

    /** 两把不同接入凭据可以指向同一实体命名空间。 */
    private long key(long shared) {
        AccessKey key = new AccessKey();
        key.agentId = agent.id;
        key.name = "测试接入";
        key.tenantId = 1L;
        key.createdAt = LocalDateTime.now();
        key.enabled = true;
        key.tokenHash = ToolOperationLedger.digest(UUID.randomUUID().toString());
        key.prefix = "fixture";
        keys.insert(key);
        AccessKeyScope scope = new AccessKeyScope();
        scope.id = key.id;
        scope.scopeId = shared == 0 ? key.id : shared;
        identities.insert(scope);
        return key.id;
    }

    /** 创建服务、审核启用和挂载。目录开关默认必须关闭。 */
    private long bindClock() {
        Map<String, Object> row = center.save(null, json.createObjectNode()
                .put("name", "时区-" + UUID.randomUUID()).put("protocol", "LOCAL"));
        long id = (Long) row.get("id");
        assertFalse(json.valueToTree(row).at("/tools/0/enabled").asBoolean());
        assertEquals(2L, center.select(id, 1, List.of("current_time")).get("revision"));
        return (Long) center.bind(agent.id, id, 2, "current_time", "clock").get("id");
    }

    /** 验证按接入凭据授权、参数覆盖、撤权和解绑。 */
    @Test void scopeIsPerKeyEvenWhenMemoryIsShared() {
        long plugin = bindClock();
        long first = key(0);
        long second = key(first);
        String version = center.grants(first).get("version").toString();
        ConsoleContext.clear();
        assertTrue(mounted.forAccess(agent.id, first).isEmpty());
        ConsoleContext.set(admin);
        center.grant(first, version, List.of(plugin));
        assertThrows(MemoryConflictException.class, new Executable() {
            public void execute() { center.grant(first, version, List.of()); }
        });
        ConsoleContext.clear();
        String stamp = directory.accessStamp(agent.id, first);
        assertEquals(1, mounted.forAccess(agent.id, first).size());
        assertTrue(mounted.forAccess(agent.id, second).isEmpty());
        ObjectNode input = json.createObjectNode();
        input.putObject("clock").put("zone", "UTC");
        assertEquals(1, mounted.validateParameters(agent.id, first, input).size());
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { mounted.validateParameters(agent.id, second, input); }
        });
        AgentPlugin instance = plugins.selectById(plugin);
        assertEquals("", instance.endpointUrl);
        AgentPlugin resolved = directory.resolve(instance);
        assertNotSame(instance, resolved);
        assertEquals("LOCAL", resolved.protocol);
        assertEquals("CATALOG", instance.protocol);
        assertEquals("CATALOG", plugins.selectById(plugin).protocol);
        ConsoleContext.set(admin);
        center.grant(first, center.grants(first).get("version").toString(), List.of());
        ConsoleContext.clear();
        assertNotEquals(stamp, directory.accessStamp(agent.id, first));
        assertTrue(mounted.forAccess(agent.id, first).isEmpty());
        ConsoleContext.set(admin);
        mounted.delete(agent.id, plugin);
        assertTrue(mounted.list(agent.id).isEmpty());
    }

    /** 停用即时生效；旧修订号、跨租户主键和引用中的删除请求全部拒绝。 */
    @Test void staleChangeAndCrossTenantReferencesFailClosed() {
        long plugin = bindClock();
        long serverId = directory.status(plugins.selectById(plugin)).serverId();
        long access = key(0);
        center.select(serverId, 2L, List.of());
        assertFalse(directory.status(plugins.selectById(plugin)).ready());
        assertThrows(MemoryConflictException.class, new Executable() {
            public void execute() { center.select(serverId, 2, List.of("current_time")); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { center.delete(serverId, 3); }
        });
        TenantContext.set(987654L);
        ConsoleContext.clear();
        assertNull(servers.selectById(serverId));
        assertNull(plugins.selectById(plugin));
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { center.grants(access); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { center.select(serverId, 3L, List.of("current_time")); }
        });
    }

    /** 修改连接凭据不能让旧挂载静默切换为新账号，管理响应不得包含密钥。 */
    @Test void secretsAndEndpointChangesInvalidateReviewedBindings() {
        ObjectNode form = json.createObjectNode().put("name", "测试接口").put("protocol", "HTTP_JSON")
                .put("endpointUrl", "https://fixture.invalid/path").put("authType", "API_KEY")
                .put("authHeader", "X-API-Key").put("authToken", "fixture-only-1");
        form.putObject("tool").put("name", "lookup").put("description", "查询").putObject("inputSchema").put("type","object");
        Map<String, Object> view = center.save(null, form);
        long serverId = (Long) view.get("id");
        assertFalse(view.toString().contains("fixture-only"));
        assertNotEquals("fixture-only-1", servers.selectById(serverId).authCipher);
        center.select(serverId, 1, List.of("lookup"));
        long id = (Long) center.bind(agent.id, serverId, 2, "lookup", "lookup").get("id");
        assertNull(plugins.selectById(id).authCipher);
        form.put("revision", 2).put("authToken", "fixture-only-2");
        center.save(serverId, form);
        center.select(serverId, 3, List.of("lookup"));
        assertFalse(directory.status(plugins.selectById(id)).ready());
        form.put("revision", 4).put("endpointUrl", "https://other.invalid/api").put("authToken", "");
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { center.save(serverId, form); }
        });
    }

    /** 未配置密钥、已停用和目标地址变更均应在发送网络请求之前阻断。 */
    @Test void modelDraftsAreIsolatedAndSecretsNeverMoveWithEndpoint() {
        String model = "test-" + UUID.randomUUID();
        Map<String, Object> view = configs.save(null, new ModelConfigService.Input("草稿", "OPENAI", model, ""));
        long id = (Long) view.get("id");
        assertEquals(false, view.get("ready"));
        assertEquals("SPRING_AI", view.get("engine"));
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { configs.test(id); }
        });
        Map<String, Object> saved = configs.save(id, new ModelConfigService.Input(
                "停用", "OPENAI", model, "unit-fixture", null, "DIRECT", false, false, 9, false));
        assertEquals(true, saved.get("keyConfigured"));
        assertEquals(false, saved.get("ready"));
        assertFalse(saved.toString().contains("unit-fixture"));
        assertNotEquals("unit-fixture", storedModels.selectById(id).keyCiphertext);
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { models.chat("OPENAI", model, "测试", "禁止发送"); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { configs.save(id, new ModelConfigService.Input(
                    "换地址", "OPENAI", model, "", "https://api.openai.com/other", null, true, true, 10, false)); }
        });
        TenantContext.set(987654L);
        assertNull(storedModels.selectById(id));
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { configs.test(id); }
        });
    }
}
