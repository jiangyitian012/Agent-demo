package com.aic4j.security;

/** 只保存服务端认证得到的租户范围，缺失时禁止访问业务表。 */
public final class TenantContext {
    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<Long>();

    /**
     * 线程上下文只提供静态操作，禁止实例化。
     */
    private TenantContext() {}

    /**
     * 绑定经过认证的请求范围，或由调度器从启用租户清单取得的范围。
     * @param tenantId 租户标识，0 代表平台范围。
     * @throws IllegalArgumentException 标识小于零时拒绝绑定
     */
    public static void set(long tenantId) {
        if (tenantId < 0) throw new IllegalArgumentException("租户标识无效");
        CURRENT.set(tenantId);
    }

    /**
     * 在尚未确认登录态的入口读取当前绑定。
     * @return 当前租户标识，线程未绑定时返回 null
     */
    public static Long optional() { return CURRENT.get(); }

    /**
     * 访问租户数据前要求存在可信的线程绑定。
     * @return 当前租户标识
     * @throws IllegalStateException 尚未绑定时停止访问，不能回退到默认租户
     */
    public static long require() {
        Long value = CURRENT.get();
        if (value == null) throw new IllegalStateException("缺少经过认证的租户上下文");
        return value;
    }

    /**
     * 在请求或单个后台任务的 finally 中解除绑定，避免线程复用时串租户。
     */
    public static void clear() { CURRENT.remove(); }
}
