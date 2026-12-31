package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.model.KnowledgeChunkDraft;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证跨页条目、合同条款、预览调整和预处理边界。 */
class KnowledgeDocumentSegmenterTest {
    private final ObjectMapper json = new ObjectMapper();

    /**
     * 验证跨页菜谱保留本条内容和来源页码，不混入下一条菜谱，并标记待复核。
     */
    @Test
    void recipesKeepTheirOwnCrossPageStepsAndDoNotMixNextRecipe() {
        String input = "## 第 19 页\n\n# 芙蓉肉糕\n主料：猪肉。\n"
                + "## 第 20 页\n调料：淀粉。\n# 烹制方法\n①先准备食材。\n"
                + "# 烟熏排骨\n主料：猪肋排750克。\n# 烹制方法\n①先清洗排骨，入沸水锅汆\n9\n"
                + "## 第 21 页\n一下，捞出洗净。\n②调味。\n③炸制。\n④熏制。\n"
                + "# 夫妻肺片\n主料：牛肉。\n# 烹制方法\n①先煮熟。";
        List<KnowledgeChunkDraft> chunks = KnowledgeChunker.split(input, Map.of("chunkStrategy", "ENTRY", "maxChunkLength", 100, "overlapLength", 10));
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(chunks);
        assertEquals(3, units.size());
        assertEquals("芙蓉肉糕", units.get(0).title());
        assertEquals(List.of(19, 20), units.get(0).pages());
        assertEquals("烟熏排骨", units.get(1).title());
        assertEquals(List.of(20, 21), units.get(1).pages());
        assertTrue(units.get(1).text().contains("猪肋排750克"));
        assertTrue(units.get(1).text().contains("④熏制"));
        assertFalse(units.get(1).text().contains("夫妻肺片"));
        assertTrue(units.get(1).needsReview());
        assertEquals("夫妻肺片", units.get(2).title());
        int smokeChunks = 0;
        for (KnowledgeChunkDraft chunk : chunks) if (chunk.unitKey().equals(units.get(1).key())) {
            smokeChunks++;
            assertTrue(chunk.text().contains("烟熏排骨"));
            assertTrue(chunk.unitText().contains("④熏制"));
        }
        assertTrue(smokeChunks >= 1);
    }

    /**
     * 验证 OCR 的份数和时间旁注不会误判为条目标题，跨页步骤仍归属原条目。
     */
    @Test
    void ocrSideNotesDoNotBecomeTitlesAndRecipesContinueAcrossPages() {
        // 按原 PDF 第 26、27 页的版面构造模拟 OCR；时间和人数可能被识别成 Markdown 标题。
        String input = "## 第 26 页\n# 玻璃腰片\n# 4人份\n# 时间20分钟\n"
                + "主料：鲜猪腰。\n# 烹制方法\n①清洗。\n②调味。\n特点：麻辣。\n"
                + "兰花肚丝\n# 4人份\n# 小火操作难度2\n# 时间1小时\n"
                + "主料：鲜猪肚。\n# 烹制方法\n①处理猪肚，放入锅中\n"
                + "## 第 27 页\n煮熟。\n②放入兰花。\n③调味。\n"
                + "# 麻辣扁豆肚丁\n主料：鲜猪肚。";
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(
                KnowledgeChunker.split(input, Map.of("chunkStrategy", "ENTRY")));
        assertEquals(3, units.size());
        assertEquals("玻璃腰片", units.get(0).title());
        assertTrue(units.get(0).text().contains("时间20分钟"));
        assertEquals("兰花肚丝", units.get(1).title());
        assertEquals(List.of(26, 27), units.get(1).pages());
        assertTrue(units.get(1).text().contains("时间1小时"));
        assertTrue(units.get(1).text().contains("③调味"));
        assertFalse(units.get(1).text().contains("麻辣扁豆肚丁"));
        assertTrue(units.get(1).needsReview());
    }

    /**
     * 验证合同中的时间字段不会被拆成额外章节。
     */
    @Test
    void contractTimeFieldsDoNotCreateExtraHeadings() {
        String input = "## 第 1 页\n# 第一条 服务内容\n服务内容按本合同执行。\n"
                + "## 时间2026年1月\n交付时间以确认单为准。\n"
                + "# 第二条 付款约定\n付款应在十日内完成。";
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(
                KnowledgeChunker.split(input, Map.of("chunkStrategy", "SECTION")));
        assertEquals(2, units.size());
        assertTrue(units.get(0).text().contains("交付时间"));
        assertEquals("第二条 付款约定", units.get(1).title());
    }

    /**
     * 验证跨页说明保留完整续文，且与后续菜谱分开。
     */
    @Test
    void crossPageTipAndNextRecipeRemainSeparate() {
        String input = "## 第 22 页\n# 烹调小技巧——卤水的制作方法\n"
                + "原料：香料。\n# 烹制方法\n①制作香料包。\n②将水烧开，加入\n"
                + "## 第 23 页\n盐和鸡骨，继续煮。\n在实际操作中注意配比。\n"
                + "红油耳丝\n# 4人份\n# 小火操作难度2\n# 时间2小时\n主料：猪耳朵。\n"
                + "# 烹制方法\n①煮熟后切丝。";
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(
                KnowledgeChunker.split(input, Map.of("chunkStrategy", "ENTRY")));
        assertEquals(2, units.size());
        assertEquals("烹调小技巧——卤水的制作方法", units.get(0).title());
        assertEquals(List.of(22, 23), units.get(0).pages());
        assertTrue(units.get(0).text().contains("盐和鸡骨"));
        assertFalse(units.get(0).text().contains("猪耳朵"));
        assertEquals("红油耳丝", units.get(1).title());
        assertTrue(units.get(1).text().contains("时间2小时"));
        assertTrue(units.get(1).text().contains("猪耳朵"));
    }

    /**
     * 验证可能缺失后续标题时标记需要复核，不将切分结果视为可靠。
     */
    @Test
    void missingTitleAfterAnExistingEntryIsNotSilentlyTrusted() {
        String input = "## 第 1 页\n# 第一条目\n主料：原料甲。\n烹制方法\n①操作。\n"
                + "# 时间20分钟\n主料：原料乙。\n烹制方法\n①另一种操作。";
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(
                KnowledgeChunker.split(input, Map.of("chunkStrategy", "ENTRY")));
        assertEquals(1, units.size());
        assertTrue(units.get(0).needsReview());
    }

    /**
     * 验证子条款保留在父条款下，跨页续文不混入下一条款。
     */
    @Test
    void contractKeepsSubclausesAndContinuesAcrossPages() {
        String input = "## 第 3 页\n3.1 付款约定\n付款应在十日内完成。\n"
                + "3.1.1 付款方式\n通过银行转账。\n## 第 4 页\n转账费用由付款方承担。\n"
                + "3.2 违约责任\n逾期应承担约定责任。";
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(
                KnowledgeChunker.split(input, Map.of("chunkStrategy", "SECTION")));
        assertEquals(2, units.size());
        assertEquals(List.of(3, 4), units.get(0).pages());
        assertTrue(units.get(0).text().contains("3.1.1 付款方式"));
        assertTrue(units.get(0).text().contains("转账费用由付款方承担"));
        assertFalse(units.get(0).text().contains("3.2 违约责任"));
        assertTrue(units.get(0).needsReview());
    }

    /**
     * 验证预览拆分保留原始内容，并要求人工确认拆分后的条目。
     */
    @Test
    void previewEditsAndSplitsKeepSourceAndRequireConfirmation() {
        List<KnowledgeChunkDraft> chunks = KnowledgeChunker.split("# 资料\n第一段内容。第二段内容。", Map.of("chunkStrategy", "ENTRY"));
        KnowledgeDocumentSegmenter.Unit unit = KnowledgeDocumentSegmenter.units(chunks).get(0);
        ObjectNode input = json.createObjectNode();
        input.put("action", "SPLIT"); input.put("unitKey", unit.key()); input.put("offset", unit.text().indexOf("第二段"));
        List<KnowledgeChunkDraft> split = KnowledgeDocumentSegmenter.adjust(chunks, input, 500, 20);
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(split);
        assertEquals(2, units.size());
        assertTrue(units.get(0).needsReview());
        assertTrue(units.get(1).needsReview());
        ObjectNode confirm = json.createObjectNode(); confirm.put("action", "CONFIRM"); confirm.put("unitKey", units.get(0).key());
        assertFalse(KnowledgeDocumentSegmenter.units(KnowledgeDocumentSegmenter.adjust(split, confirm, 500, 20)).get(0).needsReview());
        assertEquals("# 资料\n第一段内容。第二段内容。", unit.text());
    }

    /**
     * 验证清除网址和邮箱时保留其后的中文标点与合同正文。
     */
    @Test
    void removingUrlDoesNotEraseFollowingChineseContractText() {
        String input = "访问 https://example.com，须于十日内提交。邮箱 a@example.com；逾期承担责任。";
        String output = KnowledgeChunker.preprocess(input, Map.of("removeUrlAndEmail", true));
        assertFalse(output.contains("example.com"));
        assertTrue(output.contains("，须于十日内提交。"));
        assertTrue(output.contains("；逾期承担责任。"));
    }

    /**
     * 验证普通段落可跨物理页面续接，并将不确定边界标记为待复核。
     */
    @Test
    void ordinaryParagraphCanContinueAcrossPhysicalPages() {
        String input = "## 第 5 页\n这一段在页面末尾尚未\n\n## 第 6 页\n结束。\n\n另一段独立内容。";
        List<KnowledgeDocumentSegmenter.Unit> units = KnowledgeDocumentSegmenter.units(
                KnowledgeChunker.split(input, Map.of("chunkStrategy", "TEXT")));
        assertEquals(2, units.size());
        assertEquals(List.of(5, 6), units.get(0).pages());
        assertTrue(units.get(0).text().contains("尚未"));
        assertTrue(units.get(0).text().contains("结束"));
        assertTrue(units.get(0).needsReview());
        assertEquals("TEXT", KnowledgeDocumentSegmenter.recommend(input));
    }
}
