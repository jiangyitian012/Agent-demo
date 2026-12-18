package com.aic4j.service.impl;

import java.util.ArrayList;
import java.util.List;

/** 只根据同一实体下的候选和最近用户原话，保守解析事件指代。 */
final class MemoryReferenceResolver {
    record Candidate(long id, boolean planned, List<String> evidence) {}

    private MemoryReferenceResolver() {}

    static Long resolve(
            List<String> previous, List<Candidate> candidates, boolean allowCrossSession) {
        for (int index = previous.size() - 1; index >= Math.max(0, previous.size() - 3); index--) {
            String message = previous.get(index);
            if (message == null || message.isBlank() || message.length() > 4000) continue;
            List<Long> matched = new ArrayList<Long>();
            for (Candidate candidate : candidates) {
                for (String raw : candidate.evidence()) {
                    String text = original(raw);
                    if (text.length() >= 4
                            && (message.contains(text)
                                    || (message.length() >= 4 && text.contains(message)))) {
                        matched.add(candidate.id());
                        break;
                    }
                }
            }
            if (matched.size() == 1) return matched.get(0);
            // 最近一轮出现多个事件，或提到事件却找不到对应记录时，不能继续猜更早的事件。
            if (matched.size() > 1 || MemoryChange.mentionsEvent(message)) return null;
        }
        if (!allowCrossSession) return null;
        Long found = null;
        for (Candidate candidate : candidates) {
            if (!candidate.planned()) continue;
            if (found != null) return null;
            found = candidate.id();
        }
        return found;
    }

    private static String original(String content) {
        if (content == null) return "";
        String text = content;
        int marker = text.indexOf("；最新变更：");
        if (marker >= 0) text = text.substring(0, marker);
        for (String prefix : new String[] {"原事件：", "原事件（旧时间仅供追溯）："})
            if (text.startsWith(prefix)) text = text.substring(prefix.length());
        return text.trim();
    }
}
