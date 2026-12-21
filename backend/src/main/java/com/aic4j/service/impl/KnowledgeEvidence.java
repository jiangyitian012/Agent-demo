package com.aic4j.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 排序时去掉重复章节标题；返回用户的原文及位置信息不变。 */
final class KnowledgeEvidence {
    private KnowledgeEvidence() {}

    static String rerankText(Map<String, Object> hit, ObjectMapper json) {
        String text = String.valueOf(hit.getOrDefault("quoteText", ""));
        Object raw = hit.get("metadataJson");
        if (raw == null) return text;
        try {
            JsonNode metadata = raw instanceof String ? json.readTree((String) raw) : json.valueToTree(raw);
            String type = metadata.path("chunkType").asText("");
            if (!"PARAGRAPH".equals(type) && !"LIST".equals(type)) return text;
            JsonNode headings = metadata.path("headingPath");
            if (!headings.isArray() || headings.isEmpty()) return text;
            List<String> path = new ArrayList<String>();
            for (JsonNode heading : headings) if (heading.isTextual()) path.add(heading.asText());
            String prefix = String.join(" › ", path) + "\n";
            if (text.startsWith(prefix) && !text.substring(prefix.length()).isBlank())
                return text.substring(prefix.length());
        } catch (Exception ignored) { /* 元信息不可解析时保留原文。 */ }
        return text;
    }
}
