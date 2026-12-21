package com.aic4j.service.impl;

import java.util.Collection;
import java.util.Locale;

/** 对明确问题使用相对阈值；概览问题保留跨类型记忆。 */
final class MemoryRelevance {
    private MemoryRelevance() {}

    static boolean broad(String query) {
        if (query == null) return false;
        String value = query.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return value.matches("(?s)(你|请|请问|现在|还|能|能否|可以|告诉我|说说|看看|一下)*(还记得我吗|记得我什么|了解我多少|知道我什么|我的信息|我的记忆|记住了什么|你记住我什么|whatdoyouknowaboutme|tellmeaboutme)[？?。!.]*");
    }

    static double cutoff(Collection<Double> scores, double minimum, double gap) {
        double best = Double.NEGATIVE_INFINITY;
        for (Double score : scores)
            if (score != null && Double.isFinite(score)) best = Math.max(best, score);
        double lower = Math.max(-1.0, Math.min(1.0, minimum));
        double distance = Math.max(0.0, Math.min(1.0, gap));
        return best == Double.NEGATIVE_INFINITY ? lower : Math.max(lower, best - distance);
    }
}
