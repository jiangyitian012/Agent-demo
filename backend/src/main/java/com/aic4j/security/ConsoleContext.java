package com.aic4j.security;

/** 保存当前请求的可信管理端身份。 */
public final class ConsoleContext {
    private static final ThreadLocal<ConsoleIdentity> CURRENT = new ThreadLocal<ConsoleIdentity>();
    private ConsoleContext() {}
    public static void set(ConsoleIdentity value) { CURRENT.set(value); }
    public static ConsoleIdentity optional() { return CURRENT.get(); }
    public static ConsoleIdentity require() {
        ConsoleIdentity value = CURRENT.get();
        if (value == null) throw new SecurityException("请先登录");
        return value;
    }
    public static void clear() { CURRENT.remove(); }
}
