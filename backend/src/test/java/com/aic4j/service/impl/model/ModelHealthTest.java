package com.aic4j.service.impl.model;

import com.aic4j.service.impl.outbound.OutboundLimits;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aic4j.model.ModelUnavailableException;
import com.aic4j.security.TenantContext;
import java.time.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 多租户调用保护，使用模拟时间验证冷却和并发探测，不连接任何真实上游。 */
class ModelHealthTest {
    private final Clock clock = mock(Clock.class);
    private final ModelHealth health = new ModelHealth(2, 30, clock);
    private final IllegalStateException outage = ModelUnavailableException.status(503);

    /** 从确定的租户和时间开始。 */
    @BeforeEach void start() {
        TenantContext.set(1);
        when(clock.millis()).thenReturn(1000L);
    }

    /** 避免认证信息影响后续并行测试。 */
    @AfterEach void clear() { TenantContext.clear(); }

    /** 多个实例内调用并发返回，过期的成功回包不能撤销已经触发的保护。 */
    @Test void opensOnlyForTransientFailuresAndRecoversOnce() {
        ModelHealth.Attempt late = health.begin(8, "A", false);
        health.finish(health.begin(8, "A", false), ModelUnavailableException.status(400));
        health.finish(health.begin(8, "A", false), outage);
        assertEquals("CLOSED", health.snapshot(8, "A").get("state"));
        health.finish(health.begin(8, "A", false), ModelUnavailableException.status(429));
        health.finish(late, null);
        assertEquals("OPEN", health.snapshot(8, "A").get("state"));
        assertEquals(30L, health.snapshot(8, "A").get("retryAfter"));
        assertThrows(IllegalStateException.class, new Executable() {
            public void execute() { health.begin(8, "A", false); }
        });
        when(clock.millis()).thenReturn(31000L);
        assertEquals("WAITING", health.snapshot(8, "A").get("state"));
        ModelHealth.Attempt probe = health.begin(8, "A", false);
        assertEquals("PROBING", health.snapshot(8, "A").get("state"));
        assertThrows(IllegalStateException.class, new Executable() {
            public void execute() { health.begin(8, "A", true); }
        });
        health.finish(probe, outage);
        assertEquals("OPEN", health.snapshot(8, "A").get("state"));
        health.finish(health.begin(8, "A", true), null);
        assertEquals("CLOSED", health.snapshot(8, "A").get("state"));
        assertEquals(2L, health.snapshot(8, "A").get("rejected"));
        assertEquals(6L, health.snapshot(8, "A").get("total"));
    }

    /** 同编号新版本及其他租户相互隔离，统计中没有生成记录或密钥。 */
    @Test void versionAndTenantIsolation() {
        health.finish(health.begin(5, "V1", false), outage);
        health.finish(health.begin(5, "V1", false), outage);
        assertTrue(health.snapshot(5, "V2").isEmpty());
        health.finish(health.begin(5, "V2", false), null);
        assertEquals(0L, health.snapshot(5, "V2").get("failures"));
        TenantContext.set(2);
        assertTrue(health.snapshot(5, "V1").isEmpty());
        health.finish(health.begin(5, "V1", false), null);
        assertEquals("CLOSED", health.snapshot(5, "V1").get("state"));
    }

    /** 只要有一层预算耗尽就立即拒绝，许可跨线程结束或重复归还不会泄漏配额。 */
    @Test void concurrencyAndCleanup() {
        OutboundLimits limits = new OutboundLimits(2, 1);
        OutboundLimits.Permit first = limits.acquire();
        assertThrows(IllegalStateException.class, new Executable() {
            public void execute() { limits.acquire(); }
        });
        TenantContext.set(2);
        OutboundLimits.Permit second = limits.acquire();
        TenantContext.set(3);
        assertThrows(IllegalStateException.class, new Executable() {
            public void execute() { limits.acquire(); }
        });
        first.close();
        first.close();
        try (OutboundLimits.Permit third = limits.acquire()) {
            assertNotNull(third);
        } finally {
            second.close();
        }
    }
}
