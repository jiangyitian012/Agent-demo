package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.checkpoint.Checkpoint;
import org.bsc.langgraph4j.checkpoint.DefaultKeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

/** 校验不连接 Redis 也能识别的配置错误和旧版会话兼容行为。 */
class RetainedRedisSaverTest {
    /** 零值、负值及过短的保留时间均不得使待确认动作在有效期内丢失。 */
    @Test
    void rejectShortRetentionBeforeConnecting() {
        for (int minutes : List.of(-1, 0, 10, 59)) {
            assertThrows(IllegalArgumentException.class, new Executable() {
                @Override public void execute() {
                    new RetainedRedisSaver(null, null, minutes, null);
                }
            });
        }
    }

    /** 已有名称键且没有过期时间时，沿用原始保存器，禁止擅自迁移历史。 */
    @Test
    @SuppressWarnings("unchecked")
    void keepPersistentHistoryPersistent() throws Exception {
        RedissonClient redis = mock(RedissonClient.class);
        RedisSaver legacy = mock(RedisSaver.class);
        KeyNamingStrategy keys = new DefaultKeyNamingStrategy();
        RBucket<String> name = mock(RBucket.class);
        when(redis.<String>getBucket(keys.threadNameKey("old"), StringCodec.INSTANCE)).thenReturn(name);
        when(name.remainTimeToLive()).thenReturn(-1L);
        RunnableConfig config = RunnableConfig.builder().threadId("old").build();
        Checkpoint checkpoint = mock(Checkpoint.class);
        when(legacy.put(config, checkpoint)).thenReturn(config);
        RetainedRedisSaver saver = new RetainedRedisSaver(redis, keys, 1440, legacy);
        assertSame(config, saver.put(config, checkpoint));
        verify(legacy).put(config, checkpoint);
        verify(redis, never()).getScript(StringCodec.INSTANCE);
    }

    /**
     * 两个真实图集成用例共用同一组检查，特别检查框架没有自动设置期限的元数据和索引。
     * @param redis 此次隔离测试使用的客户端
     * @param keys 项目实际键名规则
     * @param thread 当前测试生成的图线程名称
     * @param checkpoint 本次暂停时最新的检查点编号
     * @param minutes 预期保留分钟数，留出一分钟用于测试过程
     * @return 对应线程的四个键，供验证读写和回收时使用
     */
    static List<String> assertRetention(RedissonClient redis, KeyNamingStrategy keys, String thread,
            String checkpoint, int minutes) {
        String name = keys.threadNameKey(thread);
        String id = redis.<String>getBucket(name, StringCodec.INSTANCE).get();
        assertNotNull(id);
        List<String> managed = List.of(name, keys.threadKey(id), keys.checkpointsKey(id),
                keys.checkpointKey(checkpoint));
        long duration = TimeUnit.MINUTES.toMillis(minutes);
        for (String key : managed) {
            long ttl = redis.getBucket(key, StringCodec.INSTANCE).remainTimeToLive();
            assertTrue(ttl > duration - 60_000 && ttl <= duration, "检查点没有正确设置期限 " + key);
        }
        return managed;
    }
}
