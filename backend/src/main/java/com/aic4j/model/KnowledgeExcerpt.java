package com.aic4j.model;

/**
 * 为知识问答和图流程选择相同的证据窗口。只在同一个已授权的父条目内向前、向后补齐，
 * 不通过相邻分片编号读取其他文档、版本或租户的内容。
 */
public final class KnowledgeExcerpt {
    private KnowledgeExcerpt() {}

    /**
     * 优先使用完整条目。条目过大时去掉索引附加的标题，定位原始片段并保留相邻说明。
     * <p>无法唯一定位时只返回原命中片段，避免误引同名章节。预算不足则不发送该条。
     * @param source 当前条目原文
     * @param match 命中的检索子片
     * @param limit 本条可用字符数
     * @return 保留原文顺序的上下文或空字符串
     */
    public static String around(String source, String match, int limit) {
        if (limit <= 0) return "";
        if (!source.isBlank() && source.length() <= limit) return source;
        if (match.isBlank() || match.length() > limit) return "";
        String body = match;
        int at = source.indexOf(body);
        int newline = match.indexOf('\n');
        if (at < 0 && newline > 0) {
            body = match.substring(newline + 1).strip();
            at = source.indexOf(body);
        }
        if (body.isBlank() || at < 0 || source.indexOf(body, at + 1) >= 0) return match;
        // 不让一个旧版大条目耗尽全部预算。优先向前补充开头，给其他证据保留空间。
        int width = Math.min(limit, Math.max(1400, body.length()));
        int start = Math.max(0, at - (width - body.length()) * 2 / 3);
        int end = Math.min(source.length(), start + width);
        if (start > 0) {
            int next = source.indexOf('\n', start);
            if (next >= 0 && next < at) start = next + 1;
            else if (Character.isLowSurrogate(source.charAt(start))) start++;
        }
        if (end < source.length()) {
            int previous = source.lastIndexOf('\n', end - 1);
            if (previous >= at + body.length()) end = previous;
            else if (Character.isLowSurrogate(source.charAt(end))) end--;
        }
        return source.substring(start, end).strip();
    }
}
