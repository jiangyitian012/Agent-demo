package com.aic4j.service.impl;

import java.util.Locale;
import java.util.Set;

/** 只有用户明确表达且目标唯一时，才执行自动变更。 */
final class MemoryChange {
    private static final Set<String> GENERIC =
            Set.of(
                    "出差", "行程", "计划", "旅行", "旅游", "安排", "事件", "饮料", "饮品", "喜欢", "那趟", "这趟", "这次",
                    "上次");

    private MemoryChange() {}

    static String operation(String proposed, String text, String type) {
        String operation = proposed == null ? "ADD" : proposed.toUpperCase(Locale.ROOT);
        if (!Set.of("ADD", "UPDATE", "REPLACE", "CANCEL", "COMPLETE", "RETRACT", "DEFER")
                .contains(operation)) operation = "DEFER";
        boolean cancel = contains(text, "取消", "不去了", "不去出差", "作废");
        boolean retract = contains(text, "不再喜欢", "不喜欢了", "不喜欢喝", "不爱喝了");
        boolean complete = contains(text, "已经完成", "已完成", "顺利完成", "已经结束", "结束了", "已结束");
        boolean update = contains(text, "改到", "改为", "改成", "调整到", "调整为", "挪到", "推迟到", "提前到", "变更为");
        boolean restore = contains(text, "重新喜欢", "又喜欢上", "又开始喜欢");
        if ("ADD".equals(operation)) {
            if ("EVENT".equals(type) && cancel) operation = "CANCEL";
            else if ("EVENT".equals(type) && update) operation = "UPDATE";
            else if ("EVENT".equals(type) && complete) operation = "COMPLETE";
            else if ("FACT".equals(type) && retract) operation = "RETRACT";
            else if ("FACT".equals(type) && restore) operation = "REPLACE";
        }
        if ("ADD".equals(operation)) return operation;
        if ("DEFER".equals(operation) || uncertain(text)) return "DEFER";
        if ("CANCEL".equals(operation)) return "EVENT".equals(type) && cancel ? operation : "DEFER";
        if ("UPDATE".equals(operation)) return "EVENT".equals(type) && update ? operation : "DEFER";
        if ("COMPLETE".equals(operation))
            return "EVENT".equals(type) && complete ? operation : "DEFER";
        if ("RETRACT".equals(operation))
            return "FACT".equals(type) && retract ? operation : "DEFER";
        if ("REPLACE".equals(operation))
            return "FACT".equals(type) && (update || retract || restore) ? operation : "DEFER";
        return "DEFER";
    }

    static boolean uncertain(String text) {
        return contains(
                text, "如果", "假如", "假设", "要是", "也许", "可能", "考虑取消", "考虑改", "计划取消", "准备取消", "打算取消",
                "打算改", "不取消", "不会取消", "未取消", "暂不取消", "没有取消", "没取消", "不要取消", "不改", "没改", "未改");
    }

    /** 仅识别明确的代词，不让模型自行选择旧事件 ID。 */
    static boolean hasReference(String text) {
        return text != null
                && contains(
                        text, "那趟", "这趟", "那次", "这次", "那场", "这场", "那个行程", "这个行程", "这次行程", "那个出差",
                        "那件事", "这件事", "它改", "它取消");
    }

    static boolean mentionsEvent(String text) {
        return text != null
                && contains(text, "出差", "行程", "旅行", "旅游", "航班", "会议", "聚会", "面试", "婚礼", "机票");
    }

    static boolean validTarget(String source, String target) {
        return target != null
                && target.length() >= 2
                && target.length() <= 80
                && source.contains(target)
                && !GENERIC.contains(target);
    }

    static boolean compatibleEvent(String previous, String current) {
        for (String kind : new String[] {"出差", "旅游", "旅行", "会议", "航班", "机票", "婚礼", "聚会", "面试"})
            if (current.contains(kind) && !previous.contains(kind)) return false;
        return true;
    }

    private static boolean contains(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }
}
