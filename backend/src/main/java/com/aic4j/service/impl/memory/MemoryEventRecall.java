package com.aic4j.service.impl.memory;

import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEventMeta;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 长期记忆的事件召回辅助类：结合查询中的时间范围、事件状态和事件主题筛选候选。
 * 输出给模型时明确标记结构化日期及尚未关联的变更，减少把旧时间当作现状的风险。
 */
final class MemoryEventRecall {
    /**
     * 工具类只提供静态方法，不需要实例化。
     */
    private MemoryEventRecall() {}

    /**
     * 判断一条记忆是否应该参与本次事件召回。
     * 非事件和待关联条目直接保留；非历史查询默认排除已取消事件，在有时间窗口时排除已完成事件。
     * 如果查询明确提及事件主题，则保留对应事件；事件有完整起止时间时还须与查询窗口重叠。
     *
     * @param detail 记忆详情，提供类型、处理状态和事件状态
     * @param event 事件结构化时间信息，可为空
     * @param content 原始事件文本，用于判断查询是否提及具体主题
     * @param query 用户检索问题，可为空
     * @param now 解析“今天”“下周”等相对时间时使用的当前时间
     * @return 本次应保留该条记忆时为 true，应过滤时为 false
     */
    static boolean include(
            MemoryDetail detail,
            MemoryEventMeta event,
            String content,
            String query,
            LocalDateTime now) {
        // 待关联变更需要保留为不确定证据，不能按普通已确认事件直接过滤。
        if (!"EVENT".equals(detail.type) || "DEFERRED".equals(detail.status)) return true;
        String question = query == null ? "" : query;
        boolean history = contains(question, "取消", "历史", "以前", "之前", "过去", "当时", "完成", "结束");
        boolean specific = mentionsSubject(question, content);
        if ("CANCELLED".equals(detail.eventState) && !history && !specific) return false;
        // 查询明确指定时间且事件有完整起止时间时，按两个半开区间是否重叠判断。
        Optional<MemoryEventTime.Range> window = MemoryEventTime.queryWindow(question, now);
        if ("DONE".equals(detail.eventState) && window.isPresent() && !history && !specific)
            return false;
        if (window.isPresent() && event != null && event.startDate != null && event.endDate != null)
            return event.startDate.isBefore(window.get().end())
                    && event.endDate.isAfter(window.get().start());
        return true;
    }

    /**
     * 将事件整理为供模型阅读的文本，标注结构化日期、事件状态与原始内容。
     * 待关联的事件变更额外标明“不确定证据”；非事件仅清理换行。
     *
     * @param detail 记忆类型、事件状态和原文时间
     * @param event 已解析的事件时间信息，可为空
     * @param content 记忆原始内容，可为空
     * @return 可加入模型上下文的事件或普通记忆文本
     */
    static String label(MemoryDetail detail, MemoryEventMeta event, String content) {
        String text = content == null ? "" : content.replaceAll("[\\r\\n]+", " ");
        if (!"EVENT".equals(detail.type)) return text;
        String status = detail.eventState == null ? "UNKNOWN" : detail.eventState;
        String date =
                event != null && event.startDate != null
                        ? event.startDate.toString()
                        : "未解析（原文：" + (detail.eventTime == null ? "" : detail.eventTime) + "）";
        if (event != null && event.endDate != null && !"DAY".equals(event.precisionName))
            date += " 至 " + event.endDate + "（不含结束日）";
        String result = "事件（以结构化日期和状态为准，原事件中的旧时间仅供追溯）：日期=" + date + "，状态=" + status + "；" + text;
        return "DEFERRED".equals(detail.status) ? "尚未关联到具体记录，仅为不确定证据：" + result : result;
    }

    /**
     * 去掉常见时间词、疑问词和标点后，以相邻两个字符判断问题是否提到事件主题。
     * 此方法是保守的字面匹配，不代表语义识别结果。
     *
     * @param query 用户问题
     * @param content 事件原文，可为空
     * @return 任意有效双字片段出现在事件原文中时为 true
     */
    private static boolean mentionsSubject(String query, String content) {
        if (content == null) return false;
        String words =
                query.replaceAll("[\\p{Punct}\\s，。！？、；：]", "")
                        .replaceAll(
                                "下周|上周|本周|这周|明天|今天|后天|以前|之前|过去|现在|什么|哪些|多少|有没有|还有|我的|我有|是否|情况|安排|计划|行程|事件|会议|出差|旅行|旅游|航班|取消|完成|结束",
                                "");
        for (int index = 0; index + 1 < Math.min(words.length(), 120); index++)
            if (content.contains(words.substring(index, index + 2))) return true;
        return false;
    }

    /**
     * 检查文本是否包含任意一个候选词。
     *
     * @param text 待检查的用户问题
     * @param values 需要匹配的关键词
     * @return 至少包含一个关键词时为 true
     */
    private static boolean contains(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }
}
