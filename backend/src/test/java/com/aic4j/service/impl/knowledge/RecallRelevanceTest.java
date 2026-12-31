package com.aic4j.service.impl.knowledge;

import com.aic4j.service.impl.retrieval.RecallThreshold;
import com.aic4j.service.impl.memory.MemoryRelevance;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证相关性边界和来源正文的无损处理。 */
class RecallRelevanceTest {
    /**
     * 验证相关性相对阈值会过滤明显无关的候选条目。
     */
    @Test
    void relativeThresholdFiltersUnrelatedEntries() {
        assertEquals(0.72, RecallThreshold.cutoff(List.of(0.94, 0.42, 0.37), 0.50, 0.22), 0.00001);
        assertEquals(0.50, RecallThreshold.cutoff(List.of(0.41), 0.50, 0.22), 0.00001);
        assertTrue(MemoryRelevance.broad("你记得我什么？"));
        assertFalse(MemoryRelevance.broad("你记得我喜欢什么语言吗？"));
    }

    /**
     * 验证重排序使用正文，同时保留原始引用内容及来源。
     */
    @Test
    void rerankingUsesBodyButPreservesOriginalCitation() {
        String quote = "第 21 页 › ReAct 循环\n具体推理和行动内容";
        Map<String, Object> hit = Map.of("quoteText", quote, "metadataJson",
                "{\"headingPath\":[\"第 21 页\",\"ReAct 循环\"],\"chunkType\":\"PARAGRAPH\"}");
        assertEquals("具体推理和行动内容", KnowledgeEvidence.rerankText(hit, new ObjectMapper()));
        assertEquals(quote, hit.get("quoteText"));
        assertEquals(quote, KnowledgeEvidence.rerankText(Map.of("quoteText", quote), new ObjectMapper()));
    }
}
