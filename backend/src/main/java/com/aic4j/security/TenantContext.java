package com.aic4j.security;

/** 只保存服务端认证得到的租户范围，缺失时禁止访问业务表。 */
public final class TenantContext {
    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<Long>();

    private TenantContext() {}

    public static void set(long tenantId) {
        if (tenantId < 0) throw new IllegalArgumentException("租户标识无效");
        CURRENT.set(tenantId);
    }

    public static Long optional() { return CURRENT.get(); }

    public static long require() {
        Long value = CURRENT.get();
        if (value == null) throw new IllegalStateException("缺少经过认证的租户上下文");
        return value;
    }

    public static void clear() { CURRENT.remove(); }
}
