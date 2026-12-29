package com.aic4j.security;

/** 只保存服务端认证得到的租户范围，缺失时禁止访问业务表。 */
public final class TenantContext {
    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<Long>();

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     */
    private TenantContext() {}

    /**
     * 设置租户上下文的相关属性。
     * @param tenantId 租户标识。
     */
    public static void set(long tenantId) {
        if (tenantId < 0) throw new IllegalArgumentException("租户标识无效");
        CURRENT.set(tenantId);
    }

    /**
     * 处理可选相关数据，并返回处理结果。
     * @return 返回转换或统计得到的数值。
     */
    public static Long optional() { return CURRENT.get(); }

    /**
     * 校验租户上下文操作并确认是否满足约束。
     * @return 返回转换或统计得到的数值。
     */
    public static long require() {
        Long value = CURRENT.get();
        if (value == null) throw new IllegalStateException("缺少经过认证的租户上下文");
        return value;
    }

    /**
     * 删除或清理租户上下文操作。
     */
    public static void clear() { CURRENT.remove(); }
}
