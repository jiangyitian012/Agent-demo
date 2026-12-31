package com.aic4j.service.impl.memory;

import java.util.ArrayList;
import java.util.List;

/**
 * 事件指代解析器：根据同一实体的候选事件和近期用户原话，尝试确定“它”“那个行程”等指代。
 * 多个候选同时匹配或仍有歧义时返回 null，交给上层保留待关联状态。
 */
final class MemoryReferenceResolver {
    /**
     * 事件候选：id 为记忆标识，planned 表示是否仍为计划事件，evidence 保存可对照的原文。
     */
    record Candidate(long id, boolean planned, List<String> evidence) {}

    /**
     * 工具类不需要创建实例。
     */
    private MemoryReferenceResolver() {}

    /**
     * 优先用最近三条用户消息与候选事件原文进行字面匹配。
     * 最近消息同时匹配多个事件，或提到事件但无法匹配时立即返回 null，不继续猜测更早的内容。
     * 允许跨会话且没有近期线索时，仅当候选中恰好有一个计划事件才返回它的标识。
     *
     * @param previous 当前实体的历史用户消息，按时间先后排列
     * @param candidates 已限定到同一实体范围的候选事件
     * @param allowCrossSession 无近期匹配时是否允许根据唯一计划事件跨会话解析
     * @return 唯一确定的事件标识；没有候选或存在歧义时返回 null
     */
    static Long resolve(
            List<String> previous, List<Candidate> candidates, boolean allowCrossSession) {
        // 倒序检查最近三条；过长或空白消息不作为可匹配证据。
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
        // 跨会话兜底只接受唯一的计划事件，两个以上候选仍视为不确定。
        if (!allowCrossSession) return null;
        Long found = null;
        for (Candidate candidate : candidates) {
            if (!candidate.planned()) continue;
            if (found != null) return null;
            found = candidate.id();
        }
        return found;
    }

    /**
     * 从记忆文本中提取原事件部分，去掉已追加的“最新变更”及已知展示前缀。
     *
     * @param content 原始事件或带变更说明的内容，可为空
     * @return 去掉前缀和首尾空白后的原事件文本；null 返回空字符串
     */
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
