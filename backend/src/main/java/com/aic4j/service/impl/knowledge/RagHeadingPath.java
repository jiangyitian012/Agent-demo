package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * 单次解析内维护标题路径。只接受文件样式或版面模型给出的层级，不给无标题资料虚构章节。
 */
final class RagHeadingPath {
    private final TreeMap<Integer, String> headings = new TreeMap<Integer, String>();

    /**
     * 遇到新标题时替换同级标题并移除所有旧的下级标题。
     *
     * @param level 标题级别，从 1 开始
     * @param text 标题内容，超长正文不作为标题
     */
    void update(int level, String text) {
        if (level < 1 || level > 9 || text == null || text.isBlank() || text.length() > 300) return;
        headings.tailMap(level).clear();
        headings.put(level, text.strip());
    }

    /**
     * 为本次新增的分片补全路径，保留原有页码、行号以及父块文本。
     *
     * @param parts 本次文档的分片
     * @param start 当前段落写入前的分片数量
     */
    void attach(List<KnowledgeChunkDraft> parts, int start) {
        if (headings.isEmpty()) return;
        for (int index = start; index < parts.size(); index++) {
            KnowledgeChunkDraft item = parts.get(index);
            List<String> path = new ArrayList<String>(headings.values());
            path.addAll(item.headingPath());
            parts.set(index, new KnowledgeChunkDraft(item.text(), List.copyOf(path), item.chunkType(),
                    item.blockFrom(), item.blockTo(), item.unitKey(), item.unitTitle(), item.unitText(),
                    item.sourcePages(), item.needsReview()));
        }
    }
}
