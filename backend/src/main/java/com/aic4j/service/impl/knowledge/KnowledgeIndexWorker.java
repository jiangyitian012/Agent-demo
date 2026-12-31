package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.KnowledgeChunk;
import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.entity.KnowledgeTask;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.RetrievalModel;
import com.aic4j.mapper.KnowledgeChunkMapper;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeTaskMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 按租户领取知识索引任务，分批生成向量并在关系库中确认生效版本。
 * <p>
 * 模型和向量调用位于事务外。每个批次用任务状态与心跳校验执行权，
 * 最后的版本切换仍在短事务中完成。调度器负责建立和释放租户上下文。
 */
final class KnowledgeIndexWorker {
    private static final Logger LOG = LoggerFactory.getLogger(KnowledgeIndexWorker.class);
    private static final int YIELD_INTERVAL = 100;
    private static final String DRAFT_TASK = "UPSERT_DRAFT_VECTOR";

    private final KnowledgeTaskMapper tasks;
    private final KnowledgeVersionMapper versions;
    private final KnowledgeDocumentMetaMapper metadata;
    private final KnowledgeChunkMapper chunks;
    private final KnowledgeSettingsStore configurations;
    private final RetrievalModelService retrieval;
    private final TransactionTemplate transactions;

    /**
     * @param tasks 任务进度及租约
     * @param versions 文档版本和索引状态
     * @param metadata 文档当前版本指针
     * @param chunks 按序读取和标记分片
     * @param configurations 获取本租户知识库的向量配置
     * @param retrieval 向量化及向量库访问
     * @param transactions 最后确认任务和切换版本的本地事务
     */
    KnowledgeIndexWorker(KnowledgeTaskMapper tasks, KnowledgeVersionMapper versions,
            KnowledgeDocumentMetaMapper metadata, KnowledgeChunkMapper chunks, KnowledgeSettingsStore configurations,
            RetrievalModelService retrieval, TransactionTemplate transactions) {
        this.tasks = tasks;
        this.versions = versions;
        this.metadata = metadata;
        this.chunks = chunks;
        this.configurations = configurations;
        this.retrieval = retrieval;
        this.transactions = transactions;
    }

    /**
     * 处理待执行的知识索引任务：先恢复中断任务，再领取最多两个待处理任务。
     * 校验版本仍为当前发布目标后，按每批 10 条分片生成向量并写入对应 Milvus 集合；
     * 全部完成后事务切换生效版本，失败则隔离当前任务，已被替换的任务标记 SUPERSEDED。
     */
    void process() {
        recoverInterruptedTasks();
        for (KnowledgeTask task :
                tasks.selectList(
                        new QueryWrapper<KnowledgeTask>()
                                .eq("status", "PENDING")
                                .orderByAsc("available_at", "id")
                                .last("LIMIT 2"))) {
            KnowledgeVersion version = versions.selectById(task.versionId);
            if (version == null || !desiredIndex(task, version)) {
                // 其他实例可能已经领取该任务，只能替换仍处于等待状态的记录。
                tasks.update(null, new UpdateWrapper<KnowledgeTask>().eq("id", task.id)
                        .eq("status", "PENDING").set("status", "SUPERSEDED"));
                continue;
            }
            LocalDateTime claimedAt = LocalDateTime.now().withNano(0);
            int claimed = tasks.update(null, new UpdateWrapper<KnowledgeTask>().eq("id", task.id)
                    .eq("status", "PENDING").set("status", "CLAIMED").set("available_at", claimedAt));
            if (claimed != 1) {
                continue;
            }
            task.status = "CLAIMED";
            task.availableAt = claimedAt;
            try {
                buildIndex(task, version);
            } catch (Exception error) {
                recordFailure(task, error);
            }
        }
    }

    /** 每次领取前只回收无心跳或心跳超过十分钟的旧任务，保留其他实例正在处理的任务。 */
    private void recoverInterruptedTasks() {
        tasks.update(
                null,
                new UpdateWrapper<KnowledgeTask>()
                        .eq("status", "CLAIMED")
                        .and(new java.util.function.Consumer<UpdateWrapper<KnowledgeTask>>() {
                            /**
                             * 为任务恢复条件追加“没有心跳时间或心跳超过十分钟”的分组判断。
                             *
                             * @param query 正在构造的任务更新条件
                             */
                            @Override
                            public void accept(UpdateWrapper<KnowledgeTask> query) {
                                query.isNull("available_at").or().lt("available_at", LocalDateTime.now().minusMinutes(10));
                            }
                        })
                        .set("status", "PENDING"));
    }

    /**
     * 每批写入后确认进度。长草稿遇到排队任务时主动交回租约，留到下一轮继续。
     *
     * @param task 已成功领取的任务
     * @param version 领取时核验过的目标版本
     * @throws IllegalStateException 缺少配置、进度不一致、租约丢失或草稿校验失败
     */
    private void buildIndex(KnowledgeTask task, KnowledgeVersion version) {
        // 1. 恢复进度前检查集合和已写入的向量，集合丢失时从头写入。
        KnowledgeSettings config = configurations.load(task.knowledgeId);
        if (config.embeddingModelId == null) {
            throw new IllegalStateException("未配置向量模型");
        }
        RetrievalModel model = retrieval.require(config.embeddingModelId, "EMBEDDING");
        String collection = KnowledgeSearch.collection(task.knowledgeId, model.id);
        boolean existed = ensureCollection(collection, model);
        int total = Math.toIntExact(chunks.selectCount(new QueryWrapper<KnowledgeChunk>().eq("version_id", version.id)));
        if (task.total == null || task.total != total || total == 0) {
            throw new IllegalStateException("草稿分片与索引数量不一致");
        }
        int offset = resumeOffset(task, collection, total, existed);

        // 2. 只加载下一批的正文，防止大文档占用整轮调度时间。
        int checkpoint = offset;
        while (offset < total) {
            KnowledgeVersion latest = versions.selectById(task.versionId);
            if (latest == null || !desiredIndex(task, latest)) {
                break;
            }
            offset = writeBatch(version.id, model.id, collection, offset);
            heartbeat(task, offset);
            if (offset < total && offset - checkpoint >= YIELD_INTERVAL && DRAFT_TASK.equals(task.taskType)) {
                checkpoint = offset;
                if (returnIfWaiting(task)) {
                    return;
                }
            }
        }

        // 3. 草稿要求已写入的每个向量均可读，最终事务再次锁定并检查目标版本。
        if (DRAFT_TASK.equals(task.taskType)) {
            if (!task.total.equals(task.done)) {
                throw new IllegalStateException("草稿分片与索引数量不一致");
            }
            verifyIndexedRange(collection, version.id, total);
        }
        finishIndex(task.id, task.availableAt);
    }

    /**
     * @param collection 按知识库及模型构造的集合名称
     * @param model 当前绑定的向量模型
     * @return 调用前集合是否已经存在，新建集合不能沿用上一次的进度
     */
    private boolean ensureCollection(String collection, RetrievalModel model) {
        JsonNode exists = retrieval.vectorRequest("/v2/vectordb/collections/has", Map.of("collectionName", collection));
        if (exists.path("has").asBoolean(false)) {
            return true;
        }
        retrieval.vectorRequest("/v2/vectordb/collections/create", Map.of(
                "collectionName", collection, "dimension", model.dimension, "metricType", "COSINE", "autoID", false));
        return false;
    }

    /**
     * @param task 包含上次进度的任务
     * @param collection 向量集合
     * @param total 关系库中核准的分片总数
     * @param existed 当前集合在本轮开始前是否已存在
     * @return 可安全跳过的已写入分片数
     * @throws IllegalStateException 进度越界或线程已被中断
     */
    private int resumeOffset(KnowledgeTask task, String collection, int total, boolean existed) {
        int offset = task.done == null ? 0 : task.done;
        if (offset < 0 || offset > total) {
            throw new IllegalStateException("索引进度异常");
        }
        if (!existed) {
            return 0;
        }
        if (offset > 0 && DRAFT_TASK.equals(task.taskType)) {
            try {
                verifyIndexedRange(collection, task.versionId, offset);
            } catch (IllegalStateException missing) {
                if (Thread.currentThread().isInterrupted()) {
                    throw missing;
                }
                return 0;
            }
        }
        return offset;
    }

    /**
     * @param versionId 已核验的文档版本
     * @param modelId 向量模型
     * @param collection 目标集合
     * @param offset 最后完成的分片编号
     * @return 本批次成功写入后的分片编号
     * @throws IllegalStateException 编号或模型返回的向量数目异常
     */
    private int writeBatch(long versionId, long modelId, String collection, int offset) {
        List<KnowledgeChunk> batch = chunks.selectList(new QueryWrapper<KnowledgeChunk>()
                .eq("version_id", versionId).gt("chunk_no", offset).orderByAsc("chunk_no").last("LIMIT 10"));
        if (batch.isEmpty()) {
            throw new IllegalStateException("分片编号不连续");
        }
        List<String> texts = new ArrayList<>();
        for (KnowledgeChunk chunk : batch) {
            if (!Objects.equals(chunk.chunkNo, offset + texts.size() + 1)) {
                throw new IllegalStateException("分片编号不连续");
            }
            texts.add(chunk.chunkText);
        }
        List<List<Double>> vectors = retrieval.embed(modelId, texts, false);
        if (vectors.size() != batch.size()) {
            throw new IllegalStateException("向量数量与分片数量不一致");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < batch.size(); i++) {
            rows.add(Map.of("id", batch.get(i).id, "vector", vectors.get(i), "versionId", versionId));
        }
        retrieval.vectorRequest("/v2/vectordb/entities/upsert", Map.of("collectionName", collection, "data", rows));
        for (KnowledgeChunk chunk : batch) {
            chunk.vectorStatus = "INDEXED";
            chunk.updatedAt = LocalDateTime.now();
            chunks.updateById(chunk);
        }
        return offset + batch.size();
    }

    /**
     * @param task 持有旧心跳的任务
     * @param offset 关系库和向量库均已处理完的进度
     * @throws IllegalStateException 已被其他实例接管
     */
    private void heartbeat(KnowledgeTask task, int offset) {
        LocalDateTime heartbeat = LocalDateTime.now().withNano(0);
        int updated = tasks.update(null, new UpdateWrapper<KnowledgeTask>().eq("id", task.id)
                .eq("status", "CLAIMED").eq("available_at", task.availableAt)
                .set("done", offset).set("available_at", heartbeat));
        if (updated != 1) {
            throw new IllegalStateException("当前索引任务租约已变化");
        }
        task.done = offset;
        task.availableAt = heartbeat;
    }

    /**
     * @param task 已成功续约的草稿任务
     * @return 存在排队文档且成功交回执行权时为 true
     * @throws IllegalStateException 租约已发生变化
     */
    private boolean returnIfWaiting(KnowledgeTask task) {
        if (tasks.selectCount(new QueryWrapper<KnowledgeTask>().eq("status", "PENDING")) == 0) {
            return false;
        }
        int returned = tasks.update(null, new UpdateWrapper<KnowledgeTask>().eq("id", task.id)
                .eq("status", "CLAIMED").eq("available_at", task.availableAt)
                .set("status", "PENDING").set("available_at", task.availableAt));
        if (returned != 1) {
            throw new IllegalStateException("索引任务已被其他线程接管");
        }
        return true;
    }

    /**
     * 失败时只更新本实例仍持有的任务，已替换的版本不标记为失败。
     *
     * @param task 失败的任务及最后一次成功的心跳
     * @param error 外部错误只记录类型，避免请求内容进入日志
     */
    private void recordFailure(KnowledgeTask task, Exception error) {
        LOG.warn(
                "知识索引任务执行失败：taskId={}, errorType={}", task.id, error.getClass().getSimpleName());
        String safeReason = error.getMessage();
        if (safeReason != null && (safeReason.startsWith("草稿向量")
                || safeReason.equals("草稿分片与索引数量不一致")
                || safeReason.matches("Milvus 操作失败，错误码 [0-9]+"))) {
            LOG.warn("知识索引任务校验失败：taskId={}, reason={}", task.id, safeReason);
        }
        KnowledgeVersion version = versions.selectById(task.versionId);
        boolean desired = version != null && desiredIndex(task, version);
        task.status = desired ? "QUARANTINED" : "SUPERSEDED";
        task.retryCount = task.retryCount == null ? 1 : task.retryCount + 1;
        task.lastErrorCode = desired ? "INDEX_FAILED" : "";
        int changed = tasks.update(null, new UpdateWrapper<KnowledgeTask>().eq("id", task.id)
                .eq("status", "CLAIMED").eq("available_at", task.availableAt)
                .set("status", task.status).set("retry_count", task.retryCount)
                .set("last_error_code", task.lastErrorCode));
        if (changed == 1 && desired) {
            version.vectorStatus = "FAILED";
            version.updatedAt = LocalDateTime.now();
            versions.updateById(version);
        }
    }

    /**
     * 按分片编号分页核对已完成的向量，每次最多保留一百个主键，避免加载全量正文。
     *
     * @param collection 当前租户知识库的向量集合
     * @param versionId 草稿版本标识
     * @param end 最后一个已写入的分片编号
     */
    private void verifyIndexedRange(String collection, long versionId, int end) {
        for (int start = 0;
    start < end;
    start += 100) {
            int last = Math.min(start + 100, end);
            List<KnowledgeChunk> batch = chunks.selectList(new QueryWrapper<KnowledgeChunk>()
                    .select("id", "chunk_no").eq("version_id", versionId)
                    .gt("chunk_no", start).le("chunk_no", last).orderByAsc("chunk_no"));
            if (batch.size() != last - start) {
                throw new IllegalStateException("草稿分片与索引数量不一致");
            }
            verifyDraftVectors(collection, versionId, batch);
        }
    }

    /**
     * 从向量库按主键读回草稿分片，确认所有预期记录可查询且属于目标版本。
     *
     * <p>每批最多检查 100 个主键，集合名来自服务端配置，主键来自当前租户的
     * 数据库记录；出现缺失、重复或版本不一致时拒绝将草稿标记为索引完成。
     * 该检查不保证向量内容或语义召回准确率，仍需结合实际问题验收。
     *
     * @param collection 当前知识库和向量模型对应的集合
     * @param versionId 预期的草稿版本标识
     * @param pieces 数据库中属于该草稿的全部分片
     */
    private void verifyDraftVectors(String collection, long versionId, List<KnowledgeChunk> pieces) {
        for (int offset = 0;
    offset < pieces.size();
    offset += 100) {
            List<KnowledgeChunk> batch = pieces.subList(offset, Math.min(offset + 100, pieces.size()));
            List<Long> ids = new ArrayList<Long>();
            java.util.Set<Long> expected = new java.util.HashSet<Long>();
            for (KnowledgeChunk chunk : batch) {
                if (chunk.id == null || !expected.add(chunk.id)) {
                    throw new IllegalStateException("草稿分片标识无效");
                }
                ids.add(chunk.id);
            }
            JsonNode found = null;
            for (int attempt = 0; attempt < 12; attempt++) {
                found = retrieval.vectorRequest("/v2/vectordb/entities/get",
                        Map.of("collectionName", collection, "id", ids,
                                "outputFields", List.of("id", "versionId"), "consistencyLevel", "Strong"));
                if (found.isArray() && found.size() == expected.size()) {
                    break;
                }
                // 向量库可能尚未对查询节点暴露刚写入的数据；有限等待后仍不完整则拒绝发布。
                if (attempt < 11) {
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("草稿向量校验已中断", error);
                    }
                }
            }
            if (!found.isArray() || found.size() != expected.size()) {
                throw new IllegalStateException("草稿向量尚未全部可查询");
            }
            for (JsonNode row : found) {
                long id = row.path("id").asLong(-1);
                if (!expected.remove(id) || row.path("versionId").asLong(-1) != versionId) {
                    throw new IllegalStateException("草稿向量归属校验失败");
                }
            }
            if (!expected.isEmpty()) {
                throw new IllegalStateException("草稿向量校验不完整");
            }
        }
    }

    /**
     * 检查索引任务指向的版本是否仍是文档当前发布目标。
     *
     * @param task 待处理的索引任务
     * @param version 任务对应的知识版本
     * @return 版本仍为当前发布目标时为 true
     */
    private boolean desiredIndex(KnowledgeTask task, KnowledgeVersion version) {
        KnowledgeDocumentMeta meta = metadata.selectById(task.documentId);
        // 草稿索引允许在发布前构建，但必须仍属于原文档且保持草稿状态。
        if (DRAFT_TASK.equals(task.taskType)) {
            return meta != null && Objects.equals(task.documentId, version.documentId)
                    && Objects.equals(task.knowledgeId, version.knowledgeId)
                    && "DRAFT".equals(version.publishStatus);
        }
        return meta != null && Objects.equals(meta.currentVersionId, version.id)
                && "PUBLISHED".equals(version.publishStatus);
    }

    /**
     * 在同一事务中检查索引进度与当前版本，完成后下线旧版本并标记新版本已索引。
     * 如果任务对应版本已被替换或进度不完整，则将任务标记 SUPERSEDED。
     *
     * @param taskId 已完成批处理的索引任务标识
     * @param heartbeat 该执行线程最后成功续约的时间
     */
    private void finishIndex(final long taskId, final LocalDateTime heartbeat) {
        transactions.execute(new TransactionCallback<Void>() {
            /**
             * 锁定文档元数据，原子更新新旧版本状态和任务结果。
             *
             * @param status Spring 提供的事务状态
             * @return 此事务不返回业务值，固定为 null
             */
            @Override
            public Void doInTransaction(TransactionStatus status) {
                KnowledgeTask task = tasks.selectOne(new QueryWrapper<KnowledgeTask>()
                        .eq("id", taskId).eq("status", "CLAIMED").eq("available_at", heartbeat).last("FOR UPDATE"));
                if (task == null) {
                    return null;
                }
                KnowledgeDocumentMeta meta = metadata.selectOne(new QueryWrapper<KnowledgeDocumentMeta>()
                        .eq("id", task.documentId).last("FOR UPDATE"));
                KnowledgeVersion version = versions.selectById(task.versionId);
                // 草稿索引完成时只更新草稿和任务，不切换当前发布版本，也不下线历史版本。
                if (DRAFT_TASK.equals(task.taskType)) {
                    boolean completeDraft = meta != null && version != null
                            && Objects.equals(task.documentId, version.documentId)
                            && Objects.equals(task.knowledgeId, version.knowledgeId)
                            && "DRAFT".equals(version.publishStatus) && Objects.equals(task.done, task.total);
                    if (completeDraft) {
                        version.vectorStatus = "INDEXED";
                        version.updatedAt = LocalDateTime.now();
                        versions.updateById(version);
                        task.status = "SUCCEEDED";
                    } else {
                        task.status = "SUPERSEDED";
                    }
                    task.lastErrorCode = "";
                    task.availableAt = LocalDateTime.now();
                    tasks.updateById(task);
                    return null;
                }
                boolean complete = meta != null && version != null && Objects.equals(meta.currentVersionId, version.id)
                        && "PUBLISHED".equals(version.publishStatus) && Objects.equals(task.done, task.total);
                if (complete) {
                    for (KnowledgeVersion old : versions.selectList(new QueryWrapper<KnowledgeVersion>()
                            .eq("document_id", task.documentId).eq("publish_status", "PUBLISHED"))) {
                        if (Objects.equals(old.id, version.id)) {
                            continue;
                        }
                        old.publishStatus = "OFFLINE";
                        old.vectorStatus = "OFFLINE";
                        old.updatedAt = LocalDateTime.now();
                        versions.updateById(old);
                    }
                    version.vectorStatus = "INDEXED";
                    version.updatedAt = LocalDateTime.now();
                    versions.updateById(version);
                    task.status = "SUCCEEDED";
                } else {
                    task.status = "SUPERSEDED";
                }
                task.lastErrorCode = "";
                task.availableAt = LocalDateTime.now();
                tasks.updateById(task);
                return null;
            }
        });
    }
}
