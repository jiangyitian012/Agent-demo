package com.aic4j.service.impl.knowledge;

import java.util.ArrayList;
import java.util.List;

/**
 * 在单个原始内容块内部按自然边界切分文本。
 *
 * <p>优先使用换行和句末标点，其次使用逗号或空白；没有合适边界时才按长度截取。
 * 切分不会改写、删除或重排原文，也不会把 UTF-16 代理对拆开。
 */
public final class RagTextSplitter {
    /** 工具类不需要创建实例。 */
    private RagTextSplitter() {}

    /**
     * 把一个原始段落或版面块切成长度受限的连续子片。
     *
     * @param text 单个内容块的完整原文；不在不同内容块之间合并
     * @param maximum 每个子片允许的最大 UTF-16 字符数，至少为 2
     * @return 保留原文顺序的子片；按顺序拼接等于输入文本
     */
    public static List<String> split(String text, int maximum) {
        if (text == null || maximum < 2) throw new IllegalArgumentException("分片原文或长度无效");
        List<String> result = new ArrayList<String>();
        int start = 0;
        while (start < text.length()) {
            int hardEnd = Math.min(text.length(), start + maximum);
            if (hardEnd < text.length() && Character.isLowSurrogate(text.charAt(hardEnd))) hardEnd--;
            if (hardEnd <= start) throw new IllegalStateException("无法安全切分文本");
            int end = hardEnd;
            if (hardEnd < text.length()) {
                int minimum = Math.min(hardEnd, start + Math.max(1, maximum / 2));
                int sentence = findBoundary(text, minimum, hardEnd, true);
                if (sentence > start) end = sentence;
                else {
                    int phrase = findBoundary(text, minimum, hardEnd, false);
                    if (phrase > start) end = phrase;
                }
            }
            result.add(text.substring(start, end));
            start = end;
        }
        return result;
    }

    /**
     * 从长度上限向前寻找优先级相同的最后一个边界。
     *
     * @param text 原始文本
     * @param minimum 允许寻找的最早位置
     * @param end 当前片段的长度上限，不包含该位置
     * @param sentence true 搜索句末或换行，false 搜索逗号或空白
     * @return 边界之后的位置；没有边界返回 -1
     */
    private static int findBoundary(String text, int minimum, int end, boolean sentence) {
        for (int index = end - 1; index >= minimum; index--) {
            char character = text.charAt(index);
            if (sentence) {
                if (character == '\n' || character == '。' || character == '！' || character == '？'
                        || character == '；' || character == '!' || character == '?' || character == ';')
                    return index + 1;
                // 小数点不视为句子边界，避免把数值从小数点处分开。
                if (character == '.' && !(index > 0 && index + 1 < text.length()
                        && Character.isDigit(text.charAt(index - 1)) && Character.isDigit(text.charAt(index + 1))))
                    return index + 1;
            } else if (character == '，' || character == ',' || Character.isWhitespace(character)) {
                return index + 1;
            }
        }
        return -1;
    }
}
