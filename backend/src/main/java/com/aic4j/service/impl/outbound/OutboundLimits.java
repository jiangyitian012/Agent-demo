package com.aic4j.service.impl.outbound;

import com.aic4j.security.TenantContext;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 为阻塞式上游请求限制单实例并发量，防止某个租户占满所有工作线程。
 * 模型和工具复用预算，获取许可后才发起网络请求，退出作用域后立即释放。
 */
@Component
public final class OutboundLimits {
    private final int global;
    private final int perTenant;
    private final Map<Long, Integer> running = new HashMap<Long, Integer>();
    private int total;

    /** 并发上限独立于模型和凭据，切换模型不能绕开租户限制。 */
    public OutboundLimits(@Value("${app.outbound.global:48}") int global,
            @Value("${app.outbound.per-tenant:12}") int perTenant) {
        if (global < 1 || perTenant < 1) throw new IllegalArgumentException("外部调用并发限制必须为正数");
        this.global = global;
        this.perTenant = perTenant;
    }

    /** 立即拒绝超限请求，等待确认及检查点暂停期间不占用许可。 */
    public synchronized Permit acquire() {
        long tenant = TenantContext.require();
        int count = running.getOrDefault(tenant, 0);
        if (count >= perTenant || total >= global) throw new IllegalStateException("外部调用并发已达上限，请稍后重试");
        running.put(tenant, count + 1);
        total++;
        return new Permit(tenant);
    }

    /** 许可只释放一次。租户空闲时立即移除计数器。 */
    public final class Permit implements AutoCloseable {
        private final long tenant;
        private boolean closed;
        private Permit(long tenant) { this.tenant = tenant; }

        public void close() {
            synchronized (OutboundLimits.this) {
                if (closed) return;
                closed = true;
                int count = running.get(tenant);
                if (count == 1) running.remove(tenant);
                else running.put(tenant, count - 1);
                total--;
            }
        }
    }
}
