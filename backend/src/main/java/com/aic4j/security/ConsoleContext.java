package com.aic4j.security;

/** 保存当前请求的可信管理端身份。 */
public final class ConsoleContext {
    private static final ThreadLocal<ConsoleIdentity> CURRENT = new ThreadLocal<ConsoleIdentity>();
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     */
    private ConsoleContext() {}
    /**
     * 设置控制台上下文的相关属性。
     * @param value 映射值。
     */
    public static void set(ConsoleIdentity value) { CURRENT.set(value); }
    /**
     * 处理可选相关数据，并返回处理结果。
     * @return 返回本次处理得到的可选对象或结果。
     */
    public static ConsoleIdentity optional() { return CURRENT.get(); }
    /**
     * 校验控制台上下文操作并确认是否满足约束。
     * @return 返回本次处理得到的控制台上下文操作对象或结果。
     */
    public static ConsoleIdentity require() {
        ConsoleIdentity value = CURRENT.get();
        if (value == null) throw new SecurityException("请先登录");
        return value;
    }
    /**
     * 删除或清理控制台上下文操作。
     */
    public static void clear() { CURRENT.remove(); }
}
