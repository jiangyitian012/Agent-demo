package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aic4j.entity.KnowledgeChunk;
import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.entity.KnowledgeTask;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.RetrievalModel;
import com.aic4j.mapper.KnowledgeChunkMapper;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeSettingsMapper;
import com.aic4j.mapper.KnowledgeTaskMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.service.RetrievalModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** 使用隔离数据验证索引调度的领取、写入、恢复、失败和事务边界。 */
class KnowledgeIndexWorkerTest {
    private final KnowledgeTaskMapper tasks = mock(KnowledgeTaskMapper.class);
    private final KnowledgeVersionMapper versions = mock(KnowledgeVersionMapper.class);
    private final KnowledgeDocumentMetaMapper metadata = mock(KnowledgeDocumentMetaMapper.class);
    private final KnowledgeChunkMapper chunks = mock(KnowledgeChunkMapper.class);
    private final KnowledgeSettingsMapper settings = mock(KnowledgeSettingsMapper.class);
    private final RetrievalModelService retrieval = mock(RetrievalModelService.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final ObjectMapper json = new ObjectMapper();
    private final KnowledgeIndexWorker worker = new KnowledgeIndexWorker(tasks, versions, metadata, chunks,
            new KnowledgeSettingsStore(settings), retrieval, new TransactionTemplate(manager));
    private final KnowledgeTask task = new KnowledgeTask();
    private final KnowledgeVersion version = new KnowledgeVersion();
    private final KnowledgeChunk chunk = new KnowledgeChunk();

    /** 模拟当前租户的一条待索引任务，所有外部操作均由测试替身记录。 */
    @BeforeEach
    void prepare() {
        task.id = 1L;
        task.knowledgeId = 2L;
        task.documentId = 3L;
        task.versionId = 4L;
        task.status = "PENDING";
        task.total = 1;
        task.done = 0;
        version.id = task.versionId;
        version.knowledgeId = task.knowledgeId;
        version.documentId = task.documentId;
        version.publishStatus = "PUBLISHED";
        chunk.id = 5L;
        chunk.chunkNo = 1;
        chunk.chunkText = "样本";
        KnowledgeDocumentMeta meta = new KnowledgeDocumentMeta();
        meta.currentVersionId = version.id;
        KnowledgeSettings config = new KnowledgeSettings();
        config.embeddingModelId = 6L;
        RetrievalModel model = new RetrievalModel();
        model.id = config.embeddingModelId;
        model.dimension = 2;

        when(tasks.selectList(any())).thenReturn(List.of(task));
        when(tasks.update(isNull(), any())).thenReturn(1);
        when(tasks.selectOne(any())).thenReturn(task);
        when(versions.selectById(4L)).thenReturn(version);
        when(metadata.selectById(3L)).thenReturn(meta);
        when(metadata.selectOne(any())).thenReturn(meta);
        when(settings.selectById(2L)).thenReturn(config);
        when(chunks.selectCount(any())).thenReturn(1L);
        when(chunks.selectList(any())).thenReturn(List.of(chunk));
        when(retrieval.require(6L, "EMBEDDING")).thenReturn(model);
        when(retrieval.vectorRequest(eq("/v2/vectordb/collections/has"), any()))
                .thenReturn(json.valueToTree(Map.of("has", true)));
        when(retrieval.embed(6L, List.of("样本"), false)).thenReturn(List.of(List.of(0.0, 1.0)));
        when(manager.getTransaction(any())).thenReturn(transaction);
    }

    /** 正常发布时完成进度、索引状态和事务提交必须同时可见。 */
    @Test
    void marksPublishedVersionAfterWrite() {
        worker.process();
        assertEquals(1, task.done);
        assertEquals("SUCCEEDED", task.status);
        assertEquals("INDEXED", version.vectorStatus);
        verify(retrieval).vectorRequest(eq("/v2/vectordb/entities/upsert"), any());
        verify(manager).commit(transaction);
    }

    /** 已完成草稿恢复时必须回查向量归属，不能重复调用向量模型或改变发布状态。 */
    @Test
    void resumesCompletedDraftWithoutPublishing() {
        task.taskType = "UPSERT_DRAFT_VECTOR";
        task.done = 1;
        version.publishStatus = "DRAFT";
        when(retrieval.vectorRequest(eq("/v2/vectordb/entities/get"), any()))
                .thenReturn(json.valueToTree(List.of(Map.of("id", 5L, "versionId", 4L))));
        worker.process();
        assertEquals("SUCCEEDED", task.status);
        assertEquals("DRAFT", version.publishStatus);
        verify(retrieval, never()).embed(eq(6L), any(), eq(false));
        verify(manager).commit(transaction);
    }

    /** 失去待处理任务的领取权时，不得执行模型请求。 */
    @Test
    void skipsTaskAlreadyClaimed() {
        when(tasks.update(isNull(), any())).thenReturn(0);
        worker.process();
        verifyNoInteractions(retrieval, manager);
    }

    /** 分片顺序异常应隔离本轮任务，不能写向量或切换版本。 */
    @Test
    void quarantinesInvalidSequence() {
        chunk.chunkNo = 2;
        worker.process();
        assertEquals("QUARANTINED", task.status);
        assertEquals("FAILED", version.vectorStatus);
        verify(retrieval, never()).vectorRequest(eq("/v2/vectordb/entities/upsert"), any());
        verifyNoInteractions(manager);
    }
}
