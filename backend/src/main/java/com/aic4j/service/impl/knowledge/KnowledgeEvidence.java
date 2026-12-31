package com.aic4j.service.impl.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 知识证据文本辅助类：为重排序生成尽量聚焦正文的输入。
 * 这里只处理提交重排序模型的文本，不修改返回给用户的原文与来源信息。
 */
final class KnowledgeEvidence {
    /**
     * 工具类仅提供静态方法，不需要创建实例。
     */
    private KnowledgeEvidence() {}

    /**
     * 对普通段落和列表分片移除开头重复的章节路径，避免标题干扰重排序。
     * 元数据缺失、解析失败、类型不符或移除后正文为空时保留原文。
     *
     * @param hit 包含 quoteText 和可选 metadataJson 的召回结果
     * @param json 用于解析分片结构元数据的 JSON 工具
     * @return 发送给重排序模型的正文文本
     */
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
