package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.KnowledgeChunk;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证精确术语、中文查询与两路候选融合。 */
class KnowledgeHybridSearchTest {
    private KnowledgeChunk chunk(long id, String text) {
        KnowledgeChunk item = new KnowledgeChunk();
        item.id = id;
        item.chunkText = text;
        return item;
    }

    @Test
    void textRecallFindsExactIdentifiersAndRejectsUnrelatedText() {
        List<KnowledgeChunk> chunks = List.of(
                chunk(1, "LangGraph4j 使用 StateGraph 构建图。"),
                chunk(2, "LangChain 也可以构建图。"),
                chunk(3, "天气与饮食。"));
        List<KnowledgeHybridSearch.TextScore> hits = KnowledgeHybridSearch.text("LangGraph4j", chunks, 5);
        assertEquals(1, hits.size());
        assertEquals(1L, hits.get(0).chunkId());
        assertTrue(KnowledgeHybridSearch.text("不存在的编号 XR-7003", chunks, 5).isEmpty());
    }

    @Test
    void fusionRewardsAgreementAndKeepsBothSourceScores() {
        List<Map<String, Object>> vector = List.of(
                Map.of("chunkId", 1L, "score", 0.8), Map.of("chunkId", 2L, "score", 0.7));
        List<Map<String, Object>> text = List.of(
                Map.of("chunkId", 2L, "score", 3.0), Map.of("chunkId", 3L, "score", 2.0));
        List<Map<String, Object>> result = KnowledgeHybridSearch.fuse(vector, text, 3);
        assertEquals(2L, result.get(0).get("chunkId"));
        assertEquals(0.7, result.get(0).get("vectorScore"));
        assertEquals(3.0, result.get(0).get("textScore"));
        assertEquals("RRF", result.get(0).get("scoreType"));
    }
}
