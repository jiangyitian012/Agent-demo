package com.aic4j.service.impl.conversation;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.junit.jupiter.api.AfterEach;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 回收隔离测试中由第三方或技能评测创建的会话。
 * <p>
 * 开放接口的线程包含接入方和授权版本，管理端的清空操作无法覆盖该范围。
 * 只登记本例内部返回的线程和回执，不扫描其他用户的键，不清空逻辑库。
 */
public abstract class GraphFixtureCleanup {
    @Autowired private RedisSaver saver;
    @Autowired private RedissonClient redis;
    @Autowired private KeyNamingStrategy keys;
    @Autowired private TurnReceipts receipts;
    private final Map<String, String> tracked = new LinkedHashMap<>();

    /**
     * 核实新建智能体对应的完整线程名和请求摘要，保留到当前断言全部结束。
     *
     * @param agentId 本次测试创建的智能体主键
     * @param result 内部图结果，不能使用第三方提供的标识
     */
    protected final void trackGraph(long agentId, Map<?, ?> result) {
        String thread = String.valueOf(result.get("threadId"));
        String turn = String.valueOf(result.get("turnId"));
        if (!thread.matches("agent-" + agentId + "-[a-f0-9]{64}(:key:[1-9][0-9]*)?(:rag:[0-9a-f-]{36})?")
                || !turn.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException("无法确认本次回归生成的图线程");
        }
        tracked.put(turn, thread);
    }

    /** 校验映射值为标准 UUID，按 RedisSaver 约定清理检查点，最后按原值释放名称映射。 */
    @AfterEach
    protected final void releaseTrackedGraph() {
        for (Map.Entry<String, String> item : tracked.entrySet()) {
            RBucket<String> name = redis.getBucket(keys.threadNameKey(item.getValue()), StringCodec.INSTANCE);
            String id = name.get();
            if (id != null) {
                if (!UUID.fromString(id).toString().equals(id)) throw new IllegalStateException("测试线程映射异常");
                saver.cleanupThread(id);
                name.compareAndSet(id, null);
            }
            receipts.clear(item.getKey());
        }
        tracked.clear();
    }
}
