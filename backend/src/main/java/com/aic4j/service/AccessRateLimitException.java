package com.aic4j.service;

/**
 * 已通过认证的接入请求超出当前时间窗的额度。
 * <p>
 * 对外仅告知等待秒数，不透露租户编号、其他应用使用量与剩余额度。
 */
public final class AccessRateLimitException extends RuntimeException {
    private final long retryAfter;

    /** 毫秒向上取整，避免客户端在窗口重置之前立即重发。 */
    public AccessRateLimitException(long remainingMillis) {
        super("调用频率超过限制，请稍后重试");
        retryAfter = Math.max(1, (Math.min(remainingMillis, 60000) + 999) / 1000);
    }

    /** HTTP Retry-After 头要求使用整数秒。 */
    public long retryAfter() { return retryAfter; }
}
