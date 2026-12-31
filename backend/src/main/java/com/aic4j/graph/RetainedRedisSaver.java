package com.aic4j.graph;

import com.aic4j.service.MemoryConflictException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;
import org.bsc.langgraph4j.checkpoint.Checkpoint;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.redisson.api.RBucket;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

/**
 * 在 LangGraph4j 的 RedisSaver 外统一管理普通、调试和兼容会话的检查点期限。
 * <p>
 * 1.8.20 在新增检查点时只为名称映射和快照设置期限，替换快照也不一定继承期限。
 * 每次成功写入后对齐当前线程的四个键，避免进程在等待确认期间退出后永久保留索引。
 * 旧版持久线程继续使用原保存器，读取、查询待办和无效确认均不续期。
 */
public final class RetainedRedisSaver implements BaseCheckpointSaver {
    /**
     * 核对映射、线程、索引和最新快照后一次性设置期限。快照按写入时间独立过期。
     * 每次最多清理八项，普通写入只增加一个检查点。缩小配置后随新写入逐步收敛。
     * 仅处理当前线程已设期限的快照。旧版永久记录、正在更新的快照和最新恢复点不参与裁剪。
     */
    private static final String RENEW = """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] or
               redis.call('EXISTS', KEYS[2], KEYS[3], KEYS[4]) ~= 3 or
               not redis.call('ZSCORE', KEYS[3], ARGV[2]) then return 0 end
            for i = 1, 4 do redis.call('PEXPIRE', KEYS[i], ARGV[3]) end
            local excess = redis.call('ZCARD', KEYS[3]) - tonumber(ARGV[5])
            local newest = redis.call('ZRANGE', KEYS[3], -1, -1)[1]
            for _, id in ipairs(redis.call('ZRANGE', KEYS[3], 0, 7)) do
                if id ~= ARGV[2] and id ~= newest then
                    local snapshot = ARGV[4] .. id
                    local ttl = redis.call('PTTL', snapshot)
                    if ttl == -2 or (excess > 0 and ttl >= 0) then
                        if ttl >= 0 then redis.call('UNLINK', snapshot) end
                        excess = excess - redis.call('ZREM', KEYS[3], id)
                    end
                end
            end
            return 1
            """;

    private final RedissonClient redis;
    private final KeyNamingStrategy keys;
    private final String lifetimeMillis;
    /** 当前会话最多保留的节点快照数，与传给模型的历史对话轮数独立。 */
    private final String maxCheckpoints;
    private final RedisSaver legacy;
    // 框架对每个保存器使用一把互斥锁。按线程分组，避免全部租户的 Redis 往返共用一把锁。
    private final RedisSaver[] savers = new RedisSaver[8];

    /**
     * @param redis 共享的 Redisson 客户端，不为并行会话额外建立连接池
     * @param keys 当前入口的键命名策略，兼容会话沿用自己的前缀
     * @param minutes 每份快照自写入起保留的分钟数，至少一小时，覆盖工具的十分钟确认期
     * @param legacy 已有无期限会话的原保存器，兼容入口一直按期限保存，传入空值
     */
    public RetainedRedisSaver(RedissonClient redis, KeyNamingStrategy keys, int minutes, RedisSaver legacy) {
        this(redis, keys, minutes, legacy, 256);
    }

    /**
     * 按入口独立配置检查点窗口。下限给单轮的多节点执行和工具确认留出空间。
     *
     * @param redis 项目共享客户端
     * @param keys 当前入口的键规则
     * @param minutes 快照存活分钟数
     * @param legacy 原有无期限线程的保存器，可为空
     * @param limit 每个线程的节点快照数，允许 32 至 4096
     */
    public RetainedRedisSaver(RedissonClient redis, KeyNamingStrategy keys, int minutes, RedisSaver legacy, int limit) {
        if (limit < 32 || limit > 4096) throw new IllegalArgumentException("图检查点数量必须在 32 至 4096 之间");
        this.maxCheckpoints = Integer.toString(limit);
        if (minutes < 60) throw new IllegalArgumentException("图检查点保留时间不得少于 60 分钟");
        this.redis = redis;
        this.keys = keys;
        this.lifetimeMillis = Long.toString(TimeUnit.MINUTES.toMillis(minutes));
        this.legacy = legacy;
        for (int i = 0; i < savers.length; i++) {
            savers[i] = RedisSaver.builder().redissonClient(redis).keyNamingStrategy(keys)
                    .ttl(minutes, TimeUnit.MINUTES).build();
        }
    }

    /** @return 同一线程的读写始终交给同一个保存器，外层的分布式会话锁仍负责跨实例互斥 */
    private RedisSaver saver(RunnableConfig config) {
        return savers[Math.floorMod(threadId(config).hashCode(), savers.length)];
    }

    /**
     * 委托框架编码和写入状态，随后在会话锁内联动更新该检查点的期限。
     * @param config 本轮线程及待替换的旧检查点编号
     * @param checkpoint 框架生成的新快照，替换时也以这个编号为准
     * @return 框架实际保存后返回的图配置
     * @throws Exception 保存失败或映射不一致时停止继续调度
     */
    @Override
    public RunnableConfig put(RunnableConfig config, Checkpoint checkpoint) throws Exception {
        RBucket<String> name = redis.getBucket(keys.threadNameKey(threadId(config)), StringCodec.INSTANCE);
        // PTTL = -1 表示已有永久键，-2 表示尚未建会话。历史数据不随部署自动迁移。
        if (legacy != null && name.remainTimeToLive() == -1) return legacy.put(config, checkpoint);
        RunnableConfig result = saver(config).put(config, checkpoint);
        String id = name.get();
        if (id == null) throw new MemoryConflictException("会话已过期，请新建会话");
        Long renewed = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, RENEW,
                RScript.ReturnType.INTEGER, List.<Object>of(name.getName(), keys.threadKey(id),
                        keys.checkpointsKey(id), keys.checkpointKey(checkpoint.getId())),
                id, checkpoint.getId(), lifetimeMillis, keys.checkpointKey(""), maxCheckpoints);
        if (!Long.valueOf(1L).equals(renewed)) throw new MemoryConflictException("检查点不完整，请核对会话状态");
        return result;
    }

    /**
     * 框架读取历史时会跳过丢失的快照。恢复最新状态时核对索引，避免退回到已执行动作之前的待办。
     * @param config 读取指定检查点或线程最新状态的参数
     * @return 当前可用快照，没有记录时返回空值
     */
    @Override
    public Optional<Checkpoint> get(RunnableConfig config) {
        Optional<Checkpoint> result = saver(config).get(config);
        if (result.isPresent() && config.checkPointId().isEmpty()) {
            String id = redis.<String>getBucket(keys.threadNameKey(threadId(config)), StringCodec.INSTANCE).get();
            if (id == null || !result.get().getId().equals(
                    redis.getScoredSortedSet(keys.checkpointsKey(id), StringCodec.INSTANCE).last())) {
                throw new MemoryConflictException("最新检查点不可用，已停止恢复");
            }
        }
        return result;
    }

    /** @return 框架保留的线程历史，读取不延长任何快照的期限 */
    @Override
    public Collection<Checkpoint> list(RunnableConfig config) {
        return saver(config).list(config);
    }

    /** @return 由底层保存器按框架约定释放线程后返回的标记 */
    @Override
    public Tag release(RunnableConfig config) throws Exception {
        return saver(config).release(config);
    }
}
