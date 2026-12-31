package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemorySemanticConfig;
import com.aic4j.entity.MemoryVector;
import com.aic4j.mapper.MemoryDetailMapper;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemoryLibraryMapper;
import com.aic4j.mapper.MemorySemanticConfigMapper;
import com.aic4j.mapper.MemoryVectorMapper;
import com.aic4j.mapper.RetrievalModelMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RetrievalModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

/** 通过模拟数据访问层、模型和锁验证跨批次状态，不连接外部数据库、Redis 或供应商。 */
class MemoryIndexWorkerTest {
    private final MemoryEntryMapper entries = mock(MemoryEntryMapper.class);
    private final MemoryDetailMapper details = mock(MemoryDetailMapper.class);
    private final MemoryVectorMapper vectors = mock(MemoryVectorMapper.class);
    private final MemorySemanticConfigMapper configs = mock(MemorySemanticConfigMapper.class);
    private final RetrievalModelService models = mock(RetrievalModelService.class);
    private final RedissonClient redis = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);
    @SuppressWarnings("unchecked")
    private final RBucket<String> cursor = mock(RBucket.class);
    private final MemorySemanticConfig config = new MemorySemanticConfig();
    private final MemoryIndexWorker worker = new MemoryIndexWorker(
            configs, vectors, entries, details, models, new ObjectMapper(), redis);

    /** 同一实例使用租户 7、记忆库 12 和模型 3，针对指定作用域模拟锁和游标。 */
    @BeforeEach
    void prepare() {
        TenantContext.set(7L);
        config.id = 12L;
        config.embeddingModelId = 3L;
        config.enabled = true;
        when(configs.selectList(any())).thenReturn(List.of(config));
        when(configs.selectById(12L)).thenReturn(config);
        when(redis.getLock("aic4j:memory-index:7:12:lock")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(redis.<String>getBucket("aic4j:memory-index:7:12:cursor", StringCodec.INSTANCE)).thenReturn(cursor);
    }

    /** 释放线程绑定，后续测试不能继承本例身份。 */
    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    /** 首批十条只调一次模型。下一批同时检查最新条目和剩余历史，不会重复向量化或遗留游标。 */
    @Test
    void resumesBelowLastVisitedEntryAndSkipsAlreadyIndexedRows() {
        List<MemoryEntry> page = rows(11);
        when(entries.selectList(any())).thenReturn(page);
        when(models.embed(eq(3L), anyList(), eq(false))).thenReturn(Collections.nCopies(10, List.of(1.0)));
        worker.process();

        ArgumentCaptor<MemoryVector> inserted = ArgumentCaptor.forClass(MemoryVector.class);
        verify(vectors, times(10)).insert(inserted.capture());
        verify(models).embed(eq(3L), anyList(), eq(false));
        verify(cursor).set("2", 1, TimeUnit.DAYS);
        List<MemoryVector> saved = inserted.getAllValues();
        assertEquals(11L, saved.get(0).id);
        assertTrue(MemoryIndexWorker.matches(saved.get(9), page.get(9), 3L));

        when(cursor.get()).thenReturn("2");
        when(entries.selectList(any())).thenReturn(rows(1)).thenReturn(page.subList(0, 2)).thenReturn(rows(1));
        when(vectors.selectList(any())).thenReturn(saved.subList(0, 2));
        when(models.embed(3L, List.of("记录1"), false)).thenReturn(List.of(List.of(1.0)));
        worker.process();

        verify(models).embed(3L, List.of("记录1"), false);
        verify(cursor).delete();
        verify(lock, times(2)).unlock();
        verify(vectors, times(11)).insert(any(MemoryVector.class));
        verify(details, never()).selectById(any());
        verify(vectors, never()).selectById(any());
    }

    /** 失败批次转为单条隔离。坏记录再次失败时让出进度，下轮能处理后面的正常记录。 */
    @Test
    void badDocumentDoesNotBlockTheRest() {
        when(entries.selectList(any())).thenReturn(rows(2));
        when(models.embed(eq(3L), anyList(), eq(false))).thenThrow(new IllegalStateException("模拟失败"));
        worker.process();
        verify(cursor).set("single:0", 1, TimeUnit.DAYS);
        when(cursor.get()).thenReturn("single:0");
        worker.process();
        verify(models).embed(3L, List.of("记录2"), false);
        verify(cursor).set("2", 1, TimeUnit.DAYS);
        verify(lock, times(2)).unlock();
        verify(vectors, never()).insert(any(MemoryVector.class));
    }

    /** 索引和统计使用相同的有效性规则，待确认、已过期和生成期间刚刚改写的正文不能被写入。 */
    @Test
    void rechecksVisibilityAndContentAfterEmbedding() {
        MemoryDetail expired = new MemoryDetail();
        expired.id = 3L;
        expired.status = "ACTIVE";
        expired.expiresAt = LocalDateTime.now().minusDays(1);
        MemoryDetail pending = new MemoryDetail();
        pending.id = 2L;
        pending.status = "PENDING";
        when(details.selectList(any())).thenReturn(List.of(expired, pending));
        when(entries.selectList(any())).thenReturn(rows(3));
        assertEquals(new MemoryIndexWorker.Counts(1, 0), worker.count(config));
        List<MemoryEntry> changed = rows(1);
        changed.get(0).content = "新正文";
        when(entries.selectList(any())).thenReturn(rows(3)).thenReturn(changed);
        when(models.embed(3L, List.of("记录1"), false)).thenReturn(List.of(List.of(1.0)));
        worker.process();
        verify(models).embed(3L, List.of("记录1"), false);
        verify(vectors, never()).insert(any(MemoryVector.class));
    }

    /** 当前库在本轮等待期间被停用时，不向此前的供应商发送用户原文。 */
    @Test
    void stopsBeforeModelCallWhenLibraryWasDisabled() {
        when(entries.selectList(any())).thenReturn(rows(1));
        when(configs.selectById(12L)).thenReturn(null);
        worker.process();
        verifyNoInteractions(models);
        verify(lock).unlock();
    }

    /** 写入后语义索引配置被删除时，补偿删除限定本次版本，不按 ID 无条件删除。 */
    @Test
    void removesOnlyStaleVersionWhenDisabledDuringWrite() {
        when(entries.selectList(any())).thenReturn(rows(1));
        when(configs.selectById(12L)).thenReturn(config, config, null);
        when(models.embed(3L, List.of("记录1"), false)).thenReturn(List.of(List.of(1.0)));
        worker.process();
        verify(vectors).insert(any(MemoryVector.class));
        verify(vectors).delete(any());
    }

    /** 同名库属于另一租户时改用另一把锁。其他实例已取得锁则不再查询正文或提交模型请求。 */
    @Test
    void skipsBusyLibraryAndNeverReusesAnotherTenantCursor() {
        TenantContext.set(9L);
        RLock busy = mock(RLock.class);
        when(redis.getLock("aic4j:memory-index:9:12:lock")).thenReturn(busy);
        worker.process();
        verify(busy).tryLock();
        verifyNoInteractions(lock, cursor, entries, details, vectors, models);
    }

    /** 一百零一条召回候选分三批读向量，缺少索引时保留原来的文本排序。 */
    @Test
    void batchesVectorReadsForRanking() {
        MemorySemanticServiceImpl service = new MemorySemanticServiceImpl(configs, vectors,
                mock(MemoryLibraryMapper.class), entries, details, mock(RetrievalModelMapper.class),
                models, new ObjectMapper(), redis);
        when(models.embed(3L, List.of("记录"), true)).thenReturn(List.of(List.of(1.0)));
        assertEquals(5, service.rank(12L, "记录", rows(101)).size());
        verify(vectors, times(3)).selectByIds(anyCollection());
        verify(vectors, never()).selectById(any());
    }

    /** 按数据库主键倒序构造没有额外详情的兼容历史记忆。 */
    private List<MemoryEntry> rows(long size) {
        List<MemoryEntry> page = new ArrayList<>();
        for (long id = size; id > 0; id--) {
            MemoryEntry item = new MemoryEntry();
            item.id = id;
            item.content = "记录" + id;
            item.libraryId = 12L;
            page.add(item);
        }
        return page;
    }
}
