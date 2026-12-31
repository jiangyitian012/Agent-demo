package com.aic4j.service.impl.tool;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.ToolOperation;
import com.aic4j.mapper.ToolOperationMapper;
import com.aic4j.security.TenantContext;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 只在随机命名的独立测试库中验证真实 MyBatis-Plus 条件更新、结果加密与租户隔离。
 * 测试仅操作新建的随机记录，不请求任何真实工具，不接触生产会话。
 */
@EnabledIfEnvironmentVariable(named = "AIC4J_IT_DB",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}(?:\\?.*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class ToolLedgerIntegrationTest {
    @Autowired private ToolOperationLedger ledger;
    @Autowired private ToolOperationMapper operations;

    /** 防止测试结束后在线程内遗留模拟租户。 */
    @AfterEach void clearTenant() { TenantContext.clear(); }

    /** 同一操作只有一次领取机会，恢复只能读取加密结果，另一租户看不到该记录。 */
    @Test void oneClaimAndEncryptedReplayAreScopedToTenant() {
        TenantContext.set(1L);
        String id = ToolOperationLedger.digest(UUID.randomUUID().toString());
        String scope = ToolOperationLedger.digest("isolated-scope");
        String token = UUID.randomUUID().toString();
        ToolOperation created = ledger.prepare(7L, scope, id, "notes", token);
        assertEquals("WAITING", created.status);
        assertNotEquals(token, operations.selectById(id).tokenHash);
        TenantContext.set(880007L);
        assertNull(operations.selectById(id));
        assertThrows(SecurityException.class, new Executable() {
            /** 即使得到有效凭据，其他租户也不能取得该动作执行权。 */
            @Override public void execute() { ledger.claim(scope, id, token); }
        });
        TenantContext.set(1L);
        assertNull(ledger.claim(scope, id, token));
        assertEquals("RUNNING", ledger.claim(scope, id, token).status);
        ledger.finish(scope, id, token, "已写入测试笔记");
        ToolOperation replay = ledger.claim(scope, id, token);
        assertEquals("SUCCESS", replay.status);
        assertFalse(replay.resultCipher.contains("测试笔记"));
        assertEquals("已写入测试笔记", ledger.completed(replay));
        // 即使请求返回到准备阶段，数据库唯一约束也不允许发出新的授权凭据。
        assertEquals("SUCCESS", ledger.prepare(7L, scope, id, "notes", UUID.randomUUID().toString()).status);
    }

    /** 取消、超时与结果未知是三种不同的终态，均不能重新领取。 */
    @Test void cancelledExpiredAndUnknownOperationsStayClosed() {
        TenantContext.set(1L);
        String scope = ToolOperationLedger.digest("test-scope");
        for (String status : new String[] {"CANCELLED", "EXPIRED", "UNKNOWN"}) {
            String id = ToolOperationLedger.digest(UUID.randomUUID().toString());
            String token = UUID.randomUUID().toString();
            ledger.prepare(7L, scope, id, "notes", token);
            if ("CANCELLED".equals(status)) ledger.cancel(scope, id, token);
            else if ("EXPIRED".equals(status)) {
                // 仅回拨随机测试动作的截止时间，不依赖等待或修改系统时钟。
                operations.update(null, new UpdateWrapper<ToolOperation>().eq("operation_id", id)
                        .set("expires_at", LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1)));
            } else {
                assertNull(ledger.claim(scope, id, token));
                ledger.finish(scope, id, token, null);
            }
            assertEquals(status, ledger.claim(scope, id, token).status);
        }
    }
}
