package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.model.KnowledgeChunkDraft;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证章节、问答、表格和自定义重叠不会丢失关键上下文。 */
class KnowledgeChunkerTest {
    @Test
    void autoKeepsHeadingQuestionAndTableContext() {
        String text =
                "# 账号管理\n\n## 如何重置密码？\n\n先打开设置，然后验证身份。\n\n## 产品价格\n\n| 名称 | 价格 |\n| --- | --- |\n| 基础版 | 10 元 |\n| 专业版 | 20 元 |";
        List<KnowledgeChunkDraft> chunks =
                KnowledgeChunker.split(
                        text, Map.of("chunkStrategy", "AUTO", "normalizeWhitespace", "true"));
        assertTrue(chunks.size() >= 2);
        KnowledgeChunkDraft first = chunks.get(0);
        assertEquals("QA", first.chunkType());
        assertEquals(List.of("账号管理", "如何重置密码？"), first.headingPath());
        assertTrue(first.text().contains("验证身份"));
        boolean tableWithHeader = false;
        for (KnowledgeChunkDraft item : chunks) {
            if ("TABLE".equals(item.chunkType())
                    && item.text().contains("名称")
                    && item.text().contains("10 元")) tableWithHeader = true;
            assertTrue(item.text().length() <= 500);
        }
        assertTrue(tableWithHeader);
    }

    @Test
    void customKeepsOverlapAndDoesNotSplitSurrogatePairs() {
        String text = "甲".repeat(90) + "😀" + "乙".repeat(120);
        List<KnowledgeChunkDraft> chunks =
                KnowledgeChunker.split(
                        text,
                        Map.of(
                                "chunkStrategy",
                                "CUSTOM",
                                "maxChunkLength",
                                "100",
                                "overlapLength",
                                "20"));
        assertTrue(chunks.size() >= 3);
        for (KnowledgeChunkDraft item : chunks) {
            assertTrue(item.text().length() <= 100);
            assertFalse(Character.isLowSurrogate(item.text().charAt(0)));
            assertFalse(Character.isHighSurrogate(item.text().charAt(item.text().length() - 1)));
        }
        assertTrue(chunks.get(0).text().endsWith(chunks.get(1).text().substring(0, 20)));
    }

    @Test
    void invalidOptionsAreRejected() {
        try {
            KnowledgeChunker.split("正文", Map.of("maxChunkLength", 100, "overlapLength", 100));
            fail("重叠长度不能大于分片");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
