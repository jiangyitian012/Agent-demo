package com.aic4j.service.impl.access;

import com.aic4j.security.TenantContext;
import com.aic4j.service.AccessRateLimitException;
import java.util.List;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 为第三方接入设置每租户、每把接入凭据两级请求上限。
 * <p>
 * 只有校验通过的身份才计数。用户令牌沿用签发它的接入凭据，不能换 userId 绕过限额。
 * 两级计数都保存在 Redis，多实例共享同一个时间窗。键名不包含原始凭据和终端用户信息。
 */
@Component
public final class AccessRateLimiter {
    /**
     * 原子检查两个固定窗口。第一次成功扣减时启动各自的 60 秒倒计时，拒绝时不扣另一层的额度。
     * 两个键使用同一个租户哈希标签。若同时超限，返回较长的剩余时间，避免无效重试。
     */
    private static final String SCRIPT = """
            local wait = 0
            for i = 1, 2 do
                local count = tonumber(redis.call('GET', KEYS[i]) or '0')
                if count >= tonumber(ARGV[i]) then
                    wait = math.max(wait, 1, redis.call('PTTL', KEYS[i]))
                end
            end
            if wait > 0 then return wait end
            for i = 1, 2 do
                if redis.call('INCR', KEYS[i]) == 1 then
                    redis.call('PEXPIRE', KEYS[i], 60000)
                end
            end
            return 0
            """;

    private final RedissonClient redis;
    private final int tenantLimit;
    private final int keyLimit;
    private final String namespace;

    /**
     * 实例使用相同的部署标识和额度。错误的额度直接导致启动失败，防止误配成无限调用。
     * @param redis 使用现有的 Redis 客户端
     * @param tenantLimit 单租户每分钟允许的请求数
     * @param keyLimit 单接入凭据每分钟允许的请求数
     * @param namespace 区分同一 Redis 中的不同部署环境
     */
    public AccessRateLimiter(RedissonClient redis,
            @Value("${app.access.tenant-rpm:600}") int tenantLimit,
            @Value("${app.access.key-rpm:120}") int keyLimit,
            @Value("${app.access.rate-namespace:aic4j}") String namespace) {
        if (tenantLimit < 1 || keyLimit < 1 || !namespace.matches("[A-Za-z0-9_-]{1,48}"))
            throw new IllegalArgumentException("第三方限流的额度或部署标识无效");
        this.redis = redis;
        this.tenantLimit = tenantLimit;
        this.keyLimit = keyLimit;
        this.namespace = namespace;
    }

    /**
     * 完成鉴权后扣减一个请求。仅传递服务端查到的接入凭据主键。
     * @param accessKeyId 原始接入凭据编号，不可使用共享记忆的命名空间代替
     * @throws AccessRateLimitException 超出请求额度，通知客户端等待
     * @throws IllegalStateException Redis 不可用时停止调用，避免失去限流后继续产生费用
     */
    public void acquire(long accessKeyId) {
        long tenant = TenantContext.require();
        if (tenant <= 0 || accessKeyId <= 0) throw new SecurityException("接入主体无效");
        String prefix = "aic4j:rate:{" + namespace + ":" + tenant + "}:";
        Long wait;
        try {
            wait = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, SCRIPT,
                    RScript.ReturnType.INTEGER, List.<Object>of(prefix + "all", prefix + "key:" + accessKeyId),
                    String.valueOf(tenantLimit), String.valueOf(keyLimit));
        } catch (RuntimeException error) {
            throw new IllegalStateException("接入频率校验暂不可用，请稍后重试");
        }
        if (wait == null || wait < 0) throw new IllegalStateException("接入频率校验异常");
        if (wait > 0) throw new AccessRateLimitException(wait);
    }
}
