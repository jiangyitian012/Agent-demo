package com.aic4j.service.impl.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 单轮记忆结果。具体问题按召回顺序选择，概览问题优先为每种记忆保留展示空间。 */
final class RecallResult {
    private static final int DIRECT_LIMIT = 5;
    private static final int OVERVIEW_LIMIT = 20;
    private final Map<String, List<String>> groups = new LinkedHashMap<>();
    private final List<String> ordered = new ArrayList<>();

    /** 保留旧版概览中待关联事件优先的展示顺序。 */
    RecallResult() {
        for (String kind : List.of("DEFERRED", "EVENT", "FACT", "PROFILE", "SKILL")) {
            groups.put(kind, new ArrayList<>());
        }
    }

    /**
     * @param kind 经过筛选的记忆分类
     * @param content 供模型阅读的文本
     * @return 分类受支持时返回 true，未知分类不参与调试和答案生成
     */
    boolean add(String kind, String content) {
        List<String> group = groups.get(kind);
        if (group == null) {
            return false;
        }
        group.add(content);
        ordered.add(content);
        return true;
    }

    /**
     * @param overview 是否为用户记忆概览
     * @return 保持首次出现顺序的去重文本
     */
    List<String> select(boolean overview) {
        Set<String> selected = new LinkedHashSet<>();
        if (!overview) {
            for (String item : ordered) {
                selected.add(item);
                if (selected.size() == DIRECT_LIMIT) {
                    break;
                }
            }
            return new ArrayList<>(selected);
        }
        // 每类优先取前三条，再按类型顺序补足剩余名额。
        for (List<String> group : groups.values()) {
            selected.addAll(group.subList(0, Math.min(3, group.size())));
        }
        for (List<String> group : groups.values()) {
            for (String item : group) {
                if (selected.size() >= OVERVIEW_LIMIT) {
                    return new ArrayList<>(selected);
                }
                selected.add(item);
            }
        }
        return new ArrayList<>(selected);
    }
}
