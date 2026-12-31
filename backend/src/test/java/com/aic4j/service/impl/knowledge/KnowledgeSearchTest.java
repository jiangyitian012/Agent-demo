package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aic4j.entity.Document;
import com.aic4j.entity.KnowledgeChunk;
import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.mapper.DocumentMapper;
import com.aic4j.mapper.KnowledgeChunkMapper;
import com.aic4j.mapper.KnowledgeChunkMetaMapper;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.service.RetrievalModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 验证两条知识召回路径对同一授权和引用字段的处理。使用内存样本模拟索引滞后。 */
class KnowledgeSearchTest {
    private final DocumentMapper documents = mock(DocumentMapper.class);
    private final KnowledgeVersionMapper versions = mock(KnowledgeVersionMapper.class);
    private final KnowledgeChunkMapper chunks = mock(KnowledgeChunkMapper.class);
    private final RetrievalModelService retrieval = mock(RetrievalModelService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final KnowledgeSearch search = new KnowledgeSearch(documents, mock(KnowledgeDocumentMetaMapper.class),
            versions, chunks, mock(KnowledgeChunkMetaMapper.class), retrieval, json);
    private final KnowledgeSettings settings = new KnowledgeSettings();
    private final KnowledgeChunk chunk = new KnowledgeChunk();
    private final KnowledgeVersion version = new KnowledgeVersion();

    /** 一个知识库、一份已发布文档和一个唯一可见的分片。 */
    @BeforeEach
    void prepare() {
        settings.embeddingModelId = 2L;
        Document doc = new Document();
        doc.id = 3L;
        doc.knowledgeId = 1L;
        doc.name = "测试手册";
        version.id = 4L;
        version.documentId = doc.id;
        version.knowledgeId = 1L;
        version.publishStatus = "PUBLISHED";
        version.vectorStatus = "INDEXED";
        chunk.id = 5L;
        chunk.knowledgeId = 1L;
        chunk.versionId = version.id;
        chunk.documentId = doc.id;
        chunk.chunkText = "calibration";
        when(documents.selectById(3L)).thenReturn(doc);
        when(versions.selectList(any())).thenReturn(List.of(version));
        when(versions.selectById(4L)).thenReturn(version);
        when(chunks.selectList(any())).thenReturn(List.of(chunk));
        when(chunks.selectById(5L)).thenReturn(chunk);
        when(retrieval.embed(2L, List.of("calibration"), true)).thenReturn(List.of(List.of(1.0)));
        when(retrieval.vectorRequest(anyString(), any())).thenReturn(
                json.valueToTree(List.of(Map.of("id", 5L, "distance", 0.91))));
    }

    /** 同一分片从不同通道召回时，只有分数及其类型允许不同。 */
    @Test
    void returnsSameEvidenceShape() {
        Map<String, Object> trace = new LinkedHashMap<>();
        Map<String, Object> text = search.textHits(1L, "calibration", 5, true, Set.of(3L), Set.of(4L)).get(0);
        Map<String, Object> vector = search.vectorHits(1L, settings, "calibration", 5, trace, Set.of(3L), Set.of(4L)).get(0);
        assertEquals(List.of(4L), trace.get("publishedVersionIds"));
        assertEquals("BM25", text.remove("scoreType"));
        assertEquals("VECTOR", vector.remove("scoreType"));
        assertEquals(0.91, vector.remove("score"));
        text.remove("score");
        assertEquals(text, vector);
    }

    /** 显式空授权或标签不匹配时不能向模型发送问题。 */
    @Test
    void deniesEmptyScopeBeforeEmbedding() {
        assertTrue(search.textHits(1L, "calibration", 5, true, null, Set.of()).isEmpty());
        assertTrue(search.textHits(1L, "calibration", 5, true, Set.of(9L), null).isEmpty());
        assertThrows(IllegalStateException.class, new Executable() {
            @Override
            public void execute() {
                search.vectorHits(1L, settings, "calibration", 5, null, null, Set.of());
            }
        });
        verifyNoInteractions(retrieval);
    }

    /** 索引中的条目即便命中已授权版本号，归属不符也不能用于回答。 */
    @Test
    void rejectsChunkFromDifferentKnowledgeBase() {
        chunk.knowledgeId = 99L;
        assertTrue(search.textHits(1L, "calibration", 5, true, null, null).isEmpty());
        assertTrue(search.vectorHits(1L, settings, "calibration", 5, null, null, null).isEmpty());
    }

    /** 计划查询时允许的版本，在向量调用返回前已经下线，必须丢弃。 */
    @Test
    void ignoresVersionRemovedWhileSearching() {
        KnowledgeVersion offline = new KnowledgeVersion();
        offline.id = 4L;
        offline.documentId = 3L;
        offline.knowledgeId = 1L;
        offline.publishStatus = "OFFLINE";
        offline.vectorStatus = "INDEXED";
        when(versions.selectById(4L)).thenReturn(offline);
        assertTrue(search.vectorHits(1L, settings, "calibration", 5, null, null, null).isEmpty());
    }
}
