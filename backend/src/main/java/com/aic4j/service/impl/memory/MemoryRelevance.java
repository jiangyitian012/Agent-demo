package com.aic4j.service.impl.memory;

import java.util.Locale;

/**
 * 长期记忆相关性辅助规则：识别概览类问题。
 * 只判断结果展示策略，相关性分数阈值由统一检索规则计算。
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
}
