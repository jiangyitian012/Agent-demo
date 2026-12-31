package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按 PDF 阅读顺序组装可引用的父条目，再按字符预算生成检索子片段。
 * <p>标题决定起点，换页本身不截断条目。表格、表单和局部插图保持独立，
 * 以免统计行、表单字段或图片注释被相邻正文吞并。
 */
final class RagPdfUnits {
    private static final int PARENT_LIMIT = 1600;
    private static final int CHILD_LIMIT = 500;
    private static final int OVERLAP = 20;
    private final List<KnowledgeChunkDraft> result = new ArrayList<>();
    private final Set<Integer> pages = new LinkedHashSet<>();
    private final StringBuilder content = new StringBuilder();
    private String title = "";
    private int first;
    private int last;
    private boolean uncertain;

    private RagPdfUnits() {}

    /**
     * 仅在同一连续正文内合并，输入中的子片段通过所属物理块去重。
     * @param blocks 已按物理页排序的版面块
     * @param layout 当前文档的标题字号分析结果
     * @return 可直接建立索引的草稿，结构化行保持原键和顺序
     */
    static List<KnowledgeChunkDraft> assemble(List<KnowledgeChunkDraft> blocks, RagPdfLayout layout) {
        RagPdfUnits group = new RagPdfUnits();
        String previous = null;
        for (KnowledgeChunkDraft block : blocks) {
            String type = block.chunkType();
            if (!List.of("heading", "title", "paragraph", "OCR_HEADING", "OCR_BODY").contains(type)) {
                group.flush();
                group.result.add(block);
                group.title = "";
                previous = null;
                continue;
            }
            // 一个超长原始块可能已经产生多片；这里只取一次原始父块的正文。
            if (block.unitKey().equals(previous)) continue;
            previous = block.unitKey();
            int page = block.sourcePages().get(0);
            String text = block.unitText().strip();
            // 阅读区域发生变化时不延用上一栏的标题，保留每个区块独立的引用页码。
            if (layout.hasColumns(page) || (!group.pages.isEmpty()
                    && layout.hasColumns(group.pages.iterator().next()))) {
                group.flush();
                group.title = "";
            }
            boolean heading = "OCR_HEADING".equals(type) || "heading".equals(type)
                    || "title".equals(type) || layout.headings(page).contains(text);
            if (heading && text.length() <= 160) {
                group.flush();
                group.title = text;
            }
            // 无标题时保留 SDK 的区块边界。双栏资料即使同在一页，也不应把左右两栏合成一条。
            if (group.title.isBlank() && !group.content.isEmpty()) group.flush();
            // 标题下的正文允许跨页续写，连续多页都找不到新标题时停止扩展。
            if (!group.pages.isEmpty() && !group.pages.contains(page)
                    && (group.pages.size() >= 3 || group.uncertain != block.needsReview())) {
                group.flush();
                group.title = "";
            }
            for (String piece : RagTextSplitter.split(text, PARENT_LIMIT)) {
                if (group.content.length() + piece.length() + 1 > PARENT_LIMIT) group.flush();
                if (group.content.isEmpty()) group.first = block.blockFrom();
                else group.content.append('\n');
                group.content.append(piece);
                group.last = block.blockTo();
                group.pages.add(page);
                group.uncertain |= block.needsReview();
            }
        }
        group.flush();
        return group.result;
    }

    /**
     * 固化当前条目及精确的物理页范围。长章节续段仍沿用标题，但重新计算页码和块范围。
     * <p>所有子片只在本条内部重叠，不将下一条的开头拼进当前引用。
     */
    private void flush() {
        if (content.isEmpty()) return;
        String label = title.isBlank() ? "第 " + pages.iterator().next() + " 页正文" : title;
        String key = "pdf_unit_" + first + "_" + result.size();
        var unit = new KnowledgeDocumentSegmenter.Unit(key, label, content.toString(), List.copyOf(pages), uncertain);
        for (KnowledgeChunkDraft part : KnowledgeDocumentSegmenter.chunks(List.of(unit), CHILD_LIMIT, OVERLAP)) {
            result.add(new KnowledgeChunkDraft(part.text(), part.headingPath(), "PDF_TEXT", first, last, key,
                    label, unit.text(), unit.pages(), uncertain));
        }
        pages.clear();
        content.setLength(0);
        uncertain = false;
    }
}
