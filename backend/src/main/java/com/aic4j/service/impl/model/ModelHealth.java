package com.aic4j.service.impl.model;

import com.aic4j.model.ModelUnavailableException;
import com.aic4j.security.TenantContext;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 对话模型的实例级健康统计和故障保护。
 * <p>
 * 以租户、模型配置和版本摘要分开统计，不保存输入、输出、密钥、请求地址和用户身份。
 * 计数按最近访问淘汰，重启后重新采样。绝不把失败的请求自动切换给另一个厂商。
 */
@Component
public final class ModelHealth {
    private static final int MAX_MODELS = 2048;
    private final int threshold;
    private final long cooldownMs;
    private final Clock clock;
    private final Map<Key, Counter> counters = new LinkedHashMap<Key, Counter>(64, 0.75f, true);

    /** 防止同一模型代号在不同租户、不同服务地址或换密钥之后复用同一故障状态。 */
    private record Key(long tenant, long model, String version) {}

    /** 统计字段只在当前组件的短临界区内读写，不持锁请求上游。 */
    private static final class Counter {
        private long total;
        private long failures;
        private long rejected;
        private long duration;
        private long last;
        private long epoch;
        private long until;
        private int consecutive;
        private boolean probing;
    }

    /** 为已放行的调用绑定当时的计数器与代次，迟到响应不会误关新开启的保护。 */
    static final class Attempt {
        private final Counter counter;
        private final long epoch;
        private final long start = System.nanoTime();
        private Attempt(Counter counter) { this.counter = counter; this.epoch = counter.epoch; }
    }

    /** 频繁的网络故障、HTTP 429 或 5xx 达到配置次数后暂时拒绝新请求。 */
    @Autowired
    public ModelHealth(@Value("${app.outbound.model-failures:5}") int threshold,
            @Value("${app.outbound.model-cooldown:30}") int seconds) {
        this(threshold, seconds, Clock.systemUTC());
    }

    /** 显式注入时钟，方便离线验证恢复窗口，无需在测试中真实等待数十秒。 */
    ModelHealth(int threshold, int seconds, Clock clock) {
        if (threshold < 1 || seconds < 1 || seconds > 3600) throw new IllegalArgumentException("模型保护配置无效");
        this.threshold = threshold;
        this.cooldownMs = seconds * 1000L;
        this.clock = clock;
    }

    /**
     * 普通请求在冷却期内快速失败。管理员主动测试连接可提前探测，任一时刻只允许一个恢复探测。
     * @param model 已鉴权的模型配置编号，演示模型不统计
     * @param version 模型配置版本摘要
     * @param test 是否为管理员手动测试
     * @return 调用结束后需要归还的统计凭据
     */
    synchronized Attempt begin(long model, String version, boolean test) {
        if (model == 0) return null;
        Key key = new Key(TenantContext.require(), model, version);
        Counter counter = counters.get(key);
        if (counter == null) {
            if (counters.size() >= MAX_MODELS) counters.remove(counters.keySet().iterator().next());
            counter = new Counter();
            counters.put(key, counter);
        }
        if (counter.until > 0) {
            if (counter.probing || !test && counter.until > clock.millis()) {
                counter.rejected++;
                throw new IllegalStateException("模型连续不可用，已暂停请求，请稍后重试或由管理员测试连接");
            }
            counter.probing = true;
        }
        return new Attempt(counter);
    }

    /**
     * 成功时解除保护。普通 4xx、业务校验等只计失败，不会触发其他用户的熔断。
     * @param attempt 本次调用的计数器引用
     * @param error 请求异常，调用成功时为空
     */
    synchronized void finish(Attempt attempt, Throwable error) {
        if (attempt == null) return;
        Counter counter = attempt.counter;
        counter.total++;
        counter.last = clock.millis();
        counter.duration += (System.nanoTime() - attempt.start) / 1000000;
        if (error != null) counter.failures++;
        if (attempt.epoch != counter.epoch) return;
        boolean probing = counter.probing;
        counter.probing = false;
        if (error instanceof ModelUnavailableException) {
            counter.consecutive++;
            if (probing || counter.consecutive >= threshold) {
                counter.until = clock.millis() + cooldownMs;
                counter.epoch++;
            }
        } else {
            counter.consecutive = 0;
            counter.until = 0;
        }
    }

    /** 只返回当前租户当前配置的计数，时间均为 UTC 毫秒或明确标注的秒数。 */
    public synchronized Map<String, Object> snapshot(long model, String version) {
        Counter counter = counters.get(new Key(TenantContext.require(), model, version));
        if (counter == null) return Map.of();
        long remaining = Math.max(0, counter.until - clock.millis());
        String state = counter.probing ? "PROBING" : remaining > 0 ? "OPEN"
                : counter.until > 0 ? "WAITING" : "CLOSED";
        return Map.of("state", state, "total", counter.total, "failures", counter.failures,
                "rejected", counter.rejected, "averageMs", counter.total == 0 ? 0 : counter.duration / counter.total,
                "lastAt", counter.last, "retryAfter", (remaining + 999) / 1000);
    }
}
