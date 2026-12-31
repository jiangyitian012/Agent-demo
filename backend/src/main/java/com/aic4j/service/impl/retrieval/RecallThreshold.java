package com.aic4j.service.impl.retrieval;

import java.util.Collection;

/** 知识与记忆重排共用的分数过滤规则，阈值参数由各自的召回策略提供。 */
public final class RecallThreshold {
    /** 无状态的计算规则，无需创建实例。 */
    private RecallThreshold() {}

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
        for (Double score : scores) {
            if (score != null && Double.isFinite(score)) {
                best = Math.max(best, score);
            }
        }
        double lower = Math.max(-1.0, Math.min(1.0, minimum));
        double distance = Math.max(0.0, Math.min(1.0, gap));
        return best == Double.NEGATIVE_INFINITY ? lower : Math.max(lower, best - distance);
    }
}
