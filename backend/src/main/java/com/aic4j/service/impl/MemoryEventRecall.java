package com.aic4j.service.impl;

import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEventMeta;
import java.time.LocalDateTime;
import java.util.Optional;

/** 按提问时间和事件状态筛选，并明确标注未关联变更。 */
final class MemoryEventRecall {
    private MemoryEventRecall() {}

    static boolean include(
            MemoryDetail detail,
            MemoryEventMeta event,
            String content,
            String query,
            LocalDateTime now) {
        if (!"EVENT".equals(detail.type) || "DEFERRED".equals(detail.status)) return true;
        String question = query == null ? "" : query;
        boolean history = contains(question, "取消", "历史", "以前", "之前", "过去", "当时", "完成", "结束");
        boolean specific = mentionsSubject(question, content);
        if ("CANCELLED".equals(detail.eventState) && !history && !specific) return false;
        Optional<MemoryEventTime.Range> window = MemoryEventTime.queryWindow(question, now);
        if ("DONE".equals(detail.eventState) && window.isPresent() && !history && !specific)
            return false;
        if (window.isPresent() && event != null && event.startDate != null && event.endDate != null)
            return event.startDate.isBefore(window.get().end())
                    && event.endDate.isAfter(window.get().start());
        return true;
    }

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

    private static boolean contains(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }
}
