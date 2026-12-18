package com.aic4j.model;

import java.util.List;

/** 上传预览和保存共用的分片正文及结构信息。 */
public record KnowledgeChunkDraft(
        String text, List<String> headingPath, String chunkType, int blockFrom, int blockTo) {}
