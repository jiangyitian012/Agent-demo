package com.aic4j.model;

import java.util.List;

/** 上传预览和保存共用的分片正文、来源及所属完整条目。 */
public record KnowledgeChunkDraft(
        String text, List<String> headingPath, String chunkType, int blockFrom, int blockTo,
        String unitKey, String unitTitle, String unitText, List<Integer> sourcePages,
        boolean needsReview) {
    /** 旧分片没有条目关联，保持历史调用与版本兼容。
     * @param text 待处理文本。
     * @param headingPath heading路径数据列表。
     * @param chunkType 分片类型文本值。
     * @param blockFrom block来自数值。
     * @param blockTo block到数值。
     */
    public KnowledgeChunkDraft(
            String text, List<String> headingPath, String chunkType, int blockFrom, int blockTo) {
        this(text, headingPath, chunkType, blockFrom, blockTo, "", "", "", List.of(), false);
    }
}
