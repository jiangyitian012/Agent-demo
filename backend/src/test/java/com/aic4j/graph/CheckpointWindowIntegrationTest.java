package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aic4j.config.RedisGraphConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.checkpoint.Checkpoint;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

/**
 * 使用独立 Redis 验证真实 LangGraph4j 检查点的索引、快照、过期与恢复。
 * <p>
 * 仅在显式指定本机测试端口时执行。在第 12 号逻辑库生成随机线程，只回收本次创建的线程。
 */
@EnabledIfEnvironmentVariable(named = "AIC4J_CHECKPOINT_TEST_PORT", matches = "[0-9]+")
class CheckpointWindowIntegrationTest {
    /**
     * 连续产生 45 份快照并限制为 32 份。最旧 13 个实体应释放，最新一份必须仍可恢复。
     * @throws Exception 连接、读写或清理本次测试线程失败
     */
    @Test
    void trimsOnlySnapshotsOutsideTheConfiguredWindow() throws Exception {
        int port = Integer.parseInt(System.getenv("AIC4J_CHECKPOINT_TEST_PORT"));
        assertTrue(port >= 10240 && port <= 65535, "仅接受独立高位测试端口");
        RedisGraphConfig config = new RedisGraphConfig();
        KeyNamingStrategy keys = config.graphKeys();
        RedissonClient client = config.redissonClient("127.0.0.1", port, System.getenv("REDIS_PASSWORD"), 12);
        String thread = "audit-window-" + UUID.randomUUID();
        RBucket<String> name = client.getBucket(keys.threadNameKey(thread), StringCodec.INSTANCE);
        RedisSaver delegate = config.redisSaver(client, keys);
        try {
            assertFalse(name.isExists());
            RetainedRedisSaver store = new RetainedRedisSaver(client, keys, 1440, delegate, 32);
            RunnableConfig run = RunnableConfig.builder().threadId(thread).build();
            List<String> snapshots = new ArrayList<>();
            for (int index = 0; index < 45; index++) {
                Checkpoint snapshot = Checkpoint.builder().nodeId("dst").nextNodeId("dpl")
                        .state(Map.<String, Object>of("turn", index)).build();
                store.put(run, snapshot);
                snapshots.add(snapshot.getId());
            }

            // 同时核对底层哈希和有序集合，避免出现“历史只显示 32 条、旧数据仍然一直占用空间”。
            String id = name.get();
            assertNotNull(id);
            assertEquals(32, client.getScoredSortedSet(keys.checkpointsKey(id), StringCodec.INSTANCE).size());
            assertEquals(32, store.list(run).size());
            assertEquals(snapshots.get(44), store.get(run).orElseThrow().getId());
            for (int index = 0; index < snapshots.size(); index++) {
                RBucket<String> value = client.getBucket(keys.checkpointKey(snapshots.get(index)), StringCodec.INSTANCE);
                if (index < 13) assertFalse(value.isExists());
                else assertTrue(value.remainTimeToLive() > 0);
            }
        } finally {
            try {
                String id = name.get();
                if (id != null) {
                    delegate.cleanupThread(id);
                    name.delete();
                }
            } finally {
                client.shutdown();
            }
        }
    }
}
