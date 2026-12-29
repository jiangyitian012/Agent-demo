package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 文档标签按原文比较：同组任一匹配，不同组均需匹配。 */
public final class KnowledgeTagFilter {
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     */
    private KnowledgeTagFilter() {}

    /**
     * 处理标签相关数据，并返回处理结果。
     * @param node 当前请求的 JSON 数据。
     * @return 返回符合当前查询条件的记录列表。
     */
    public static List<String> tags(JsonNode node) {
        if (!node.isArray() || node.size() > 30) throw new IllegalArgumentException("标签须为不超过 30 项的数组");
        Set<String> result = new LinkedHashSet<String>();
        for (JsonNode value : node) {
            if (!value.isTextual() || value.asText().isBlank()
                    || value.asText().codePointCount(0, value.asText().length()) > 100)
                throw new IllegalArgumentException("标签须为 1 至 100 个字符");
            String tag = value.asText();
            for (int index = 0; index < tag.length(); index++)
                if (Character.isISOControl(tag.charAt(index))) throw new IllegalArgumentException("标签不能包含控制字符");
            if (!result.add(tag)) throw new IllegalArgumentException("标签不能重复");
        }
        return new ArrayList<String>(result);
    }

    /** 解析百炼 search_filters；当前只接受文档 tags，未知条件必须拒绝。
     * @param filters 查询过滤条件。
     * @return 返回符合当前查询条件的记录列表。
     */
    public static List<List<String>> searchFilters(JsonNode filters) {
        List<List<String>> result = new ArrayList<List<String>>();
        if (filters.isMissingNode() || filters.isNull()) return result;
        if (!filters.isArray() || filters.size() > 20) throw new IllegalArgumentException("search_filters 格式无效");
        for (JsonNode filter : filters) {
            if (!filter.isObject() || filter.size() > 2 || !filter.has("tags"))
                throw new IllegalArgumentException("当前知识过滤仅支持 tags 数组");
            java.util.Iterator<String> names = filter.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (!"tags".equals(name) && !"_operator".equals(name))
                    throw new IllegalArgumentException("当前知识过滤仅支持 tags 数组");
            }
            if (filter.has("_operator") && !List.of("AND", "OR").contains(filter.path("_operator").asText()))
                throw new IllegalArgumentException("过滤关系须为 AND 或 OR");
            List<String> group = tags(filter.path("tags"));
            if (group.isEmpty()) throw new IllegalArgumentException("标签过滤条件不能为空");
            result.add(group);
        }
        return result;
    }

    /**
     * 处理分组相关数据，并返回处理结果。
     * @param node 当前请求的 JSON 数据。
     * @return 返回符合当前查询条件的记录列表。
     */
    public static List<List<String>> groups(JsonNode node) {
        List<List<String>> result = new ArrayList<List<String>>();
        if (node.isMissingNode() || node.isNull()) return result;
        if (!node.isArray() || node.size() > 20) throw new IllegalArgumentException("标签过滤格式无效");
        for (JsonNode group : node) {
            List<String> values = tags(group);
            if (values.isEmpty()) throw new IllegalArgumentException("标签过滤条件不能为空");
            result.add(values);
        }
        return result;
    }

    /**
     * 处理匹配结果相关数据，并返回处理结果。
     * @param documentTags 文档标签数据列表。
     * @param groups 分组列表。
     * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
     */
    public static boolean matches(List<String> documentTags, List<List<String>> groups) {
        for (List<String> group : groups) {
            boolean matched = false;
            for (String tag : group) if (documentTags.contains(tag)) { matched = true; break; }
            if (!matched) return false;
        }
        return true;
    }
}
