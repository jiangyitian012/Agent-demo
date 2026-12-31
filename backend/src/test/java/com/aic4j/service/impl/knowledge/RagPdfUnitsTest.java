package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.model.KnowledgeChunkDraft;
import com.aic4j.model.KnowledgeExcerpt;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;

/** 用设备目录、操作手册及无标题长文验证边界，避免分片依赖特定文档和专有词汇。 */
class RagPdfUnitsTest {
    /**
     * 实际生成具有两种字号的 PDF，验证字体识别及缺失标题时的结构推断。
     * 同一页面按表头数量和校准时间组成样式，其他文件不能继承本文件的推断。
     */
    @Test
    void learnsRepeatedLayoutInOneDocumentOnly() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            for (int i = 1; i <= 4; i++) {
                PDPage page = new PDPage();
                pdf.addPage(page);
                try (PDPageContentStream out = new PDPageContentStream(pdf, page)) {
                    out.beginText();
                    out.setFont(PDType1Font.HELVETICA, 20);
                    out.newLineAtOffset(80, 710);
                    if (i < 4) out.showText("Sensor" + i);
                    out.setFont(PDType1Font.HELVETICA, 10);
                    out.newLineAtOffset(0, -40);
                    out.showText("Please use the supplied cable to connect the device.");
                    out.endText();
                }
            }
            RagPdfLayout layout = RagPdfLayout.inspect(pdf);
            for (int i = 1; i <= 3; i++) layout.observe(i, "Sensor" + i + "\n" + i + "个探头\n校准" + i + "小时\n说明");
            String last = "记录到此结束。\n备用传感器\n6个探头\n校准2小时\n附加说明";
            assertTrue(layout.blocks(4, last).get(1).heading());
            assertEquals("备用传感器", layout.blocks(4, last).get(1).text());
            assertEquals(1, RagPdfLayout.inspect(pdf).blocks(4, last).size());
            // OCR 字符宽度与原始字形可以不同，归一化只用于比对，引用仍保留 OCR 原始写法。
            assertTrue(layout.blocks(1, "Ｓｅｎｓｏｒ１\n说明").get(0).heading());
        }
    }

    /** 页码可以被正确解码，正文的数字和标点却可能仍然乱码；数值密集的表格应排除。 */
    @Test
    void pageNumbersCannotMaskBrokenProse() {
        assertTrue(RagPdfLayout.suspiciousProse(500, 0, 3));
        assertFalse(RagPdfLayout.suspiciousProse(500, 12, 3));
        assertFalse(RagPdfLayout.suspiciousProse(500, 0, 100));
        assertFalse(RagPdfLayout.suspiciousProse(25, 0, 1));
    }

    /** 前言、跨页续文、另一个同级条目和表格必须分开，结构化表行保持原对象。 */
    @Test
    void keepsCrossPageEntryAndLeavesTableAlone() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            pdf.addPage(new PDPage());
            var row = block("table", "PDF_TABLE_ROW", 2, 6);
            var result = RagPdfUnits.assemble(List.of(block("Foreword", "paragraph", 1, 1),
                    block("Pump", "heading", 1, 2), block("Turn off", "paragraph", 1, 3),
                    block("the power.", "paragraph", 2, 4), block("Valve", "heading", 2, 5), row),
                    RagPdfLayout.inspect(pdf));
            assertEquals(4, result.size());
            assertEquals("Pump", result.get(1).unitTitle());
            assertEquals(List.of(1, 2), result.get(1).sourcePages());
            assertEquals("Pump\nTurn off\nthe power.", result.get(1).unitText());
            assertSame(row, result.get(3));
        }
    }

    /** 同一张纸上左右两栏即使共享字号也应保持各自独立，避免把右栏作为左栏的续文。 */
    @Test
    void preservesTwoSideBySideReadingAreas() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            RagPdfLayout layout = RagPdfLayout.inspect(pdf);
            var regions = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
            for (int left : new int[] {40, 320}) {
                regions.addObject().put("page number", 1).put("type", "paragraph")
                        .putArray("bounding box").add(left).add(550).add(left + 200).add(700);
            }
            assertTrue(layout.ocrPages(regions).isEmpty());
            assertTrue(layout.hasColumns(1));
            var result = RagPdfUnits.assemble(List.of(block("甲栏", "paragraph", 1, 1),
                    block("乙栏", "paragraph", 1, 2)), layout);
            assertEquals(2, result.size());
            assertFalse(result.get(0).text().contains("乙栏"));
        }
    }

    /** 长段落要限制父项和子片长度，保持源内容和非 BMP 字符完整。 */
    @Test
    void boundsBothLevelsWithoutLosingLongParagraph() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            String text = "长文本🌍无标题。".repeat(500);
            var parts = RagPdfUnits.assemble(List.of(block(text, "paragraph", 1, 1)), RagPdfLayout.inspect(pdf));
            StringBuilder joined = new StringBuilder();
            for (var part : parts) assertTrue(part.text().length() <= 500);
            for (var unit : KnowledgeDocumentSegmenter.units(parts)) {
                assertTrue(unit.text().length() <= 1600);
                joined.append(unit.text());
            }
            assertEquals(text, joined.toString());
        }
    }

    /** 即使前言没有标题，后续三级标题也能形成独立条目。 */
    @Test
    void doesNotTreatPrefaceAsLevelOne() {
        String source = "说明书版本信息\n### 阀门维护\n先断电。\n### 定期校准\n每年校准。";
        var items = KnowledgeDocumentSegmenter.units(KnowledgeDocumentSegmenter.split(source, "SMART", 500, 20));
        assertEquals(3, items.size());
        assertEquals("阀门维护", items.get(1).title());
        assertFalse(items.get(1).text().contains("校准"));
    }

    /** 历史大条目恢复必要的相邻文字；重复句或超预算时禁止任意选取一个位置。 */
    @Test
    void limitsLegacyExcerptToKnownEvidence() {
        String text = "前言".repeat(2300) + "\n调试前断电\n再关闭阀门。\n" + "后续".repeat(2000);
        String excerpt = KnowledgeExcerpt.around(text, "手册\n再关闭阀门。", 3500);
        assertTrue(excerpt.contains("调试前断电"));
        assertTrue(excerpt.length() <= 1400);
        assertEquals("前言", KnowledgeExcerpt.around(text, "前言", 800));
        assertEquals("", KnowledgeExcerpt.around(text, "关闭阀门", 2));
    }

    /** 构建带真实页码和唯一块编号的片段。 */
    private KnowledgeChunkDraft block(String value, String type, int page, int id) {
        return new KnowledgeChunkDraft(value, List.of(), type, id, id, "block-" + id, "", value, List.of(page), false);
    }
}
