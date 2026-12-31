package com.aic4j.service.impl.memory;

import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemorySemanticConfig;
import com.aic4j.entity.MemoryVector;
import com.aic4j.mapper.MemoryDetailMapper;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemorySemanticConfigMapper;
import com.aic4j.mapper.MemoryVectorMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 分批补齐可重建的长期记忆向量。当前租户由调度器绑定，所有数据库查询继续走租户拦截器。
 * <p>
 * 按条目 ID 降序循环，新增记录不会挤走尚未扫描的历史条目。游标过期、实例切换或
 * 任务中断时可安全地从最新记录重查，已经匹配模型和正文的向量不会重新提交给供应商。
 */
final class MemoryIndexWorker {
    private static final Logger LOG = LoggerFactory.getLogger(MemoryIndexWorker.class);
    private static final int PAGE_SIZE = 200;
    private static final int BATCH_SIZE = 10;
    private static final String SINGLE = "single:";

    private final MemorySemanticConfigMapper configs;
    private final MemoryVectorMapper vectors;
    private final MemoryEntryMapper entries;
    private final MemoryDetailMapper details;
    private final RetrievalModelService models;
    private final ObjectMapper json;
    private final RedissonClient redis;

    /**
     * @param configs 当前租户各库的语义配置
     * @param vectors 可重建的向量副本
     * @param entries 记忆原文，任务只读
     * @param details 用于剔除失效项的记忆详情
     * @param models 受统一并发限制的嵌入模型调用入口
     * @param json 向量序列化工具
     * @param redis 按租户和记忆库隔离任务锁与进度
     */
    MemoryIndexWorker(MemorySemanticConfigMapper configs, MemoryVectorMapper vectors, MemoryEntryMapper entries,
            MemoryDetailMapper details, RetrievalModelService models, ObjectMapper json, RedissonClient redis) {
        this.configs = configs;
        this.vectors = vectors;
        this.entries = entries;
        this.details = details;
        this.models = models;
        this.json = json;
        this.redis = redis;
    }

    /** 同一记忆库只允许一个实例取下一批。未取得锁时让出本轮，异常日志不带正文、密钥或厂商响应。 */
    void process() {
        long tenant = TenantContext.require();
        for (MemorySemanticConfig config :
                configs.selectList(new QueryWrapper<MemorySemanticConfig>().eq("enabled", true))) {
            String key = "aic4j:memory-index:" + tenant + ":" + config.id;
            try {
                RLock lock = redis.getLock(key + ":lock");
                if (!lock.tryLock()) {
                    continue;
                }
                try {
                    advance(config, redis.getBucket(key + ":cursor", StringCodec.INSTANCE));
                } finally {
                    lock.unlock();
                }
            } catch (Exception failure) {
                LOG.warn("记忆索引暂未完成，保留原文并在后续调度重试 tenant={}, library={}, error={}",
                        tenant, config.id, failure.getClass().getSimpleName());
            }
        }
    }

    /**
     * 每库每轮至多发出一次嵌入请求。历史页之外最多捎带两条最新记忆，至少给旧条目留八个名额。
     * 批量失败后下轮从同一位置逐条隔离，单条失败也前进，避免坏记录永久阻塞其余条目。
     *
     * @param config 本轮模型配置快照
     * @param cursor 上次已检查的最后一个 ID，空值表示从最新记录开始
     * @throws Exception 模型或存储失败时交给外层按库记录，其他库仍可继续
     */
    private void advance(MemorySemanticConfig config, RBucket<String> cursor) throws Exception {
        String state = cursor.get();
        boolean single = state != null && state.startsWith(SINGLE);
        long before = state == null ? 0 : Long.parseLong(single ? state.substring(SINGLE.length()) : state);
        List<MemoryEntry> page = readPage(config.id, before);
        List<MemoryEntry> work = new ArrayList<>();
        if (before > 0 && !single && !page.isEmpty()) {
            work.addAll(entries.selectList(new QueryWrapper<MemoryEntry>().select("id", "content")
                    .eq("library_id", config.id).gt("id", before).orderByDesc("id").last("LIMIT 2")));
        }
        // 额外读取的一条只用于判断是否还有下一页，不进入模型请求。
        work.addAll(page.subList(0, Math.min(page.size(), PAGE_SIZE)));
        Map<Long, MemoryVector> metadata = metadata(work);
        Map<Long, MemoryEntry> active = active(work);
        List<MemoryEntry> pending = new ArrayList<>();
        int visited = 0;
        for (MemoryEntry item : work) {
            visited++;
            if (active.containsKey(item.id) && !matches(metadata.get(item.id), item, config.embeddingModelId)) {
                pending.add(item);
                if (single || pending.size() == BATCH_SIZE) {
                    break;
                }
            }
        }
        boolean more = visited < work.size() || page.size() > PAGE_SIZE;
        String next = more ? String.valueOf(work.get(visited - 1).id) : null;
        try {
            // 枚举后可能等待了其他库的网络请求。模型已切换或索引已停用时，禁止向旧供应商发送原文。
            if (!pending.isEmpty() && stillEnabled(config)) {
                embed(config, pending, metadata);
            }
        } catch (Exception failure) {
            // 批量异常时先隔离下一条，单条异常则越过它，下一轮全库循环仍能重试。
            if (pending.size() > 1) {
                next = SINGLE + before;
            }
            throw failure;
        } finally {
            if (next != null) {
                // 禁用或移除库后游标无人刷新，一天内自动回收。
                cursor.set(next, 1, TimeUnit.DAYS);
            } else if (state != null) {
                cursor.delete();
            }
        }
    }

    /**
     * 模型调用前已按有效期、模型及摘要过滤。返回后和写入后再次核对原文与当前配置，
     * 补偿删除限定模型与内容摘要，避免删除并发产生的新版向量。
     *
     * @param config 本轮使用的库与模型
     * @param pending 按输入顺序排列的缺失或过期条目
     * @param metadata 原有向量的轻量信息，决定新增或替换
     * @throws Exception 供应商返回不完整或向量序列化失败
     */
    private void embed(MemorySemanticConfig config, List<MemoryEntry> pending,
            Map<Long, MemoryVector> metadata) throws Exception {
        List<String> texts = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        for (MemoryEntry item : pending) {
            texts.add(item.content);
            ids.add(item.id);
        }
        List<List<Double>> result = models.embed(config.embeddingModelId, texts, false);
        if (result.size() != pending.size()) {
            throw new IllegalStateException("向量数量与输入不一致");
        }
        Map<Long, MemoryEntry> current = reload(config, ids);
        List<MemoryVector> saved = new ArrayList<>();
        for (int i = 0; i < pending.size(); i++) {
            MemoryEntry item = pending.get(i);
            MemoryEntry latest = current.get(item.id);
            if (latest == null || !item.content.equals(latest.content)) {
                continue;
            }
            MemoryVector vector = new MemoryVector();
            vector.id = item.id;
            vector.modelId = config.embeddingModelId;
            vector.contentHash = hash(item.content);
            vector.dimension = result.get(i).size();
            vector.vectorJson = json.writeValueAsString(result.get(i));
            vector.updatedAt = LocalDateTime.now();
            if (metadata.containsKey(item.id)) {
                vectors.updateById(vector);
            } else {
                vectors.insert(vector);
            }
            saved.add(vector);
        }
        if (!saved.isEmpty()) {
            current = reload(config, ids);
            for (MemoryVector vector : saved) {
                if (!matches(vector, current.get(vector.id), config.embeddingModelId)) {
                    vectors.delete(new QueryWrapper<MemoryVector>().eq("id", vector.id)
                            .eq("model_id", vector.modelId).eq("content_hash", vector.contentHash));
                }
            }
        }
    }

    /** 配置页只统计有效条目与匹配的向量，无需加载向量 JSON。 */
    record Counts(long eligible, long indexed) {}

    /**
     * @param config 当前库配置，未配置时与原接口一致返回两个零
     * @return 有效记忆数和使用当前模型、当前正文的向量数
     */
    Counts count(MemorySemanticConfig config) {
        long eligible = 0;
        long indexed = 0;
        long before = 0;
        if (config != null) {
            while (true) {
                List<MemoryEntry> page = readPage(config.id, before);
                List<MemoryEntry> items = page.subList(0, Math.min(page.size(), PAGE_SIZE));
                Map<Long, MemoryVector> metadata = metadata(items);
                for (MemoryEntry item : active(items).values()) {
                    eligible++;
                    if (matches(metadata.get(item.id), item, config.embeddingModelId)) {
                        indexed++;
                    }
                }
                if (page.size() <= PAGE_SIZE) {
                    break;
                }
                before = items.get(items.size() - 1).id;
            }
        }
        return new Counts(eligible, indexed);
    }

    /** 只读取一个固定大小窗口和下一页标志，不使用随历史数量增长的 OFFSET。 */
    private List<MemoryEntry> readPage(long library, long before) {
        return entries.selectList(new QueryWrapper<MemoryEntry>().select("id", "content")
                .eq("library_id", library).lt(before > 0, "id", before)
                .orderByDesc("id").last("LIMIT " + (PAGE_SIZE + 1)));
    }

    /** 每次即将发出包含原文的请求或复核结果时，重新核对当前租户的模型配置。 */
    private boolean stillEnabled(MemorySemanticConfig config) {
        MemorySemanticConfig latest = configs.selectById(config.id);
        return latest != null && Boolean.TRUE.equals(latest.enabled)
                && Objects.equals(latest.embeddingModelId, config.embeddingModelId);
    }

    /** 模型请求期间可能发生停用、换模、迁移、改写和过期，按原库与原 ID 集重新读取。 */
    private Map<Long, MemoryEntry> reload(MemorySemanticConfig config, List<Long> ids) {
        if (!stillEnabled(config)) {
            return Map.of();
        }
        return active(entries.selectList(new QueryWrapper<MemoryEntry>().select("id", "content")
                .eq("library_id", config.id).in("id", ids)));
    }

    /** 批量读取向量标识、模型和摘要，不拉取体积较大的向量正文。 */
    private Map<Long, MemoryVector> metadata(List<MemoryEntry> page) {
        Map<Long, MemoryVector> result = new HashMap<>();
        if (!page.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (MemoryEntry item : page) {
                ids.add(item.id);
            }
            for (MemoryVector vector : vectors.selectList(new QueryWrapper<MemoryVector>()
                    .select("id", "model_id", "content_hash").in("id", ids))) {
                result.put(vector.id, vector);
            }
        }
        return result;
    }

    /** 旧条目可能没有详情，仍按有效处理。已过期、待确认、撤销或被替代的条目全部排除。 */
    private Map<Long, MemoryEntry> active(List<MemoryEntry> page) {
        Map<Long, MemoryEntry> result = new HashMap<>();
        for (MemoryEntry item : page) {
            result.put(item.id, item);
        }
        if (!result.isEmpty()) {
            LocalDateTime now = LocalDateTime.now();
            for (MemoryDetail detail : details.selectList(new QueryWrapper<MemoryDetail>()
                    .select("id", "status", "expires_at").in("id", result.keySet()))) {
                if (!"ACTIVE".equals(detail.status) || (detail.expiresAt != null && !detail.expiresAt.isAfter(now))) {
                    result.remove(detail.id);
                }
            }
        }
        return result;
    }

    /** 向量只在条目仍有效、模型一致、正文摘要未变化时参与检索。 */
    static boolean matches(MemoryVector vector, MemoryEntry item, long modelId) {
        return vector != null && item != null && Objects.equals(vector.modelId, modelId)
                && hash(item.content).equals(vector.contentHash);
    }

    /** 保持原有 UTF-8 摘要格式，已建立的历史向量无需重建。 */
    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("无法生成记忆索引", failure);
        }
    }
}
