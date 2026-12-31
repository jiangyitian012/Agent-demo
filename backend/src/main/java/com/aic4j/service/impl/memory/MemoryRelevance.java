package com.aic4j.service.impl.memory;

import java.util.Collection;
import java.util.Locale;

/**
 * 长期记忆相关性辅助规则：识别概览类问题，并为具体问题计算排序分数的过滤阈值。
 * 概览识别采用固定表达式；阈值使用有效最高分与配置下限，不负责调用向量或重排序模型。
 */
public final class MemoryRelevance {
    /**
     * 工具类只提供静态方法，不需要实例化。
     */
    private MemoryRelevance() {}

    /**
     * 判断问题是否为“你还记得我什么”等已支持的个人记忆概览表达。
     * 匹配前去除空白并统一小写；该判断是固定文本规则，不是语义分类。
     *
     * @param query 用户问题，可为空
     * @return 匹配概览表达时为 true，否则为 false
     */
    public static boolean broad(String query) {
        if (query == null) return false;
        String value = query.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return value.matches("(?s)(你|请|请问|现在|还|能|能否|可以|告诉我|说说|看看|一下)*(还记得我吗|记得我什么|了解我多少|知道我什么|我的信息|我的记忆|记住了什么|你记住我什么|whatdoyouknowaboutme|tellmeaboutme)[？?。!.]*");
    }

    /**
     * 基于最高有效分数计算相对阈值，并保证不低于配置的最低分。
     * 最低分限制在 [-1,1]、差距限制在 [0,1]；没有有限分数时只使用最低分。
     *
     * @param scores 候选结果分数，null 项和非有限值会被忽略
     * @param minimum 配置的最低可接受分数
     * @param gap 与最高分允许相差的最大值
     * @return 有效最高分减去差距后与最低分中的较大值；无有效分数时返回最低分
     */
    public static double cutoff(Collection<Double> scores, double minimum, double gap) {
        double best = Double.NEGATIVE_INFINITY;
        for (Double score : scores)
            if (score != null && Double.isFinite(score)) best = Math.max(best, score);
        double lower = Math.max(-1.0, Math.min(1.0, minimum));
        double distance = Math.max(0.0, Math.min(1.0, gap));
        return best == Double.NEGATIVE_INFINITY ? lower : Math.max(lower, best - distance);
    }
}
