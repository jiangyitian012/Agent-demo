package com.aic4j.model;

import java.util.List;
import java.util.Map;

/** 预览与确认共用同一份解析内容，避免两次解析产生差异。 */
public record KnowledgePreparedUpload(
        String filename,
        String mimeType,
        byte[] bytes,
        boolean newResource,
        Map<String, String> params,
        String text,
        List<KnowledgeChunkDraft> chunks) {}
