package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.model.KnowledgeChunkDraft;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证章节、问答、表格和自定义重叠不会丢失关键上下文。 */
class KnowledgeChunkerTest {
    /**
     * 验证自动分片保留标题、问题与表格上下文。
     */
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

    /**
     * 验证自定义分片保留相邻重叠，并避免截断 UTF-16 代理对。
     */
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

    /**
     * 验证无效的分片长度、重叠或策略配置被拒绝。
     */
    @Test
    void invalidOptionsAreRejected() {
        try {
            KnowledgeChunker.split("正文", Map.of("maxChunkLength", 100, "overlapLength", 100));
            fail("重叠长度不能大于分片");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    /**
     * 验证 PDF 目录页不作为正文分片，并保留章节标题与对应内容。
     */
    @Test
    void pdfPagesDropContentsAndKeepSectionWithItsText() {
        String text =
                "## 第 2 页\n\n目录\n\n1.1 引言 1\n\n1.2 记忆 2\n\n1.3 检索 3\n\n"
                        + "## 第 60 页\n\n# 工具使用规范\n\n这是一段示例。\n\n"
                        + "## 第 82 页\n\n3.1 用户记忆系统\n\n"
                        + "3.1.3 用户记忆的四种存储格式\n\n记忆可以保留事实及来源。\n\n"
                        + "## 第 83 页\n\n3.1 用户记忆系统\n\n下一页继续介绍用户记忆。";
        List<KnowledgeChunkDraft> chunks = KnowledgeChunker.split(text, Map.of());
        boolean foundSection = false;
        boolean continuedSection = false;
        for (KnowledgeChunkDraft item : chunks) {
            assertFalse(item.text().contains("1.1 引言 1"));
            if (item.text().contains("记忆可以保留事实及来源")) {
                foundSection = true;
                assertTrue(item.headingPath().contains("第 82 页"));
                assertTrue(item.headingPath().contains("3.1.3 用户记忆的四种存储格式"));
                assertFalse(item.headingPath().contains("工具使用规范"));
            }
            if (item.text().contains("下一页继续介绍用户记忆")) {
                continuedSection = true;
                assertTrue(item.headingPath().contains("第 83 页"));
                assertTrue(item.headingPath().contains("3.1.3 用户记忆的四种存储格式"));
            }
        }
        assertTrue(foundSection);
        assertTrue(continuedSection);
    }
}
