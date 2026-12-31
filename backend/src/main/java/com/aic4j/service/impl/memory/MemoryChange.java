package com.aic4j.service.impl.memory;

import java.util.Locale;
import java.util.Set;

/**
 * 长期记忆变更的保守判断规则：区分新增、更新、取消、完成、撤回和待确认操作。
 * 本类检查用户原话是否明确支持模型给出的动作；目标是否唯一仍由调用方另行校验。
 */
final class MemoryChange {
    private static final Set<String> GENERIC =
            Set.of(
                    "出差", "行程", "计划", "旅行", "旅游", "安排", "事件", "饮料", "饮品", "喜欢", "那趟", "这趟", "这次",
                    "上次");

    /**
     * 工具类不需要实例化。
     */
    private MemoryChange() {}

    /**
     * 将模型建议的动作与用户原话、记忆类型交叉校验。
     * 事件的取消、改期和完成，以及事实的撤回和替换，都需要原话包含相应的明确表达；
     * 动作不受支持或表述存在不确定性时返回 DEFER，避免直接改写已有记忆。
     *
     * @param proposed 模型建议的操作，null 默认为 ADD
     * @param text 用户提供的原话，用于识别明确操作和不确定表达
     * @param type 记忆类型，例如 EVENT 事件或 FACT 事实
     * @return 校验后的 ADD、UPDATE、REPLACE、CANCEL、COMPLETE、RETRACT 或 DEFER
     */
    static String operation(String proposed, String text, String type) {
        String operation = proposed == null ? "ADD" : proposed.toUpperCase(Locale.ROOT);
        if (!Set.of("ADD", "UPDATE", "REPLACE", "CANCEL", "COMPLETE", "RETRACT", "DEFER")
                .contains(operation)) operation = "DEFER";
        // 同时检查模型建议与原话：不能只凭模型给出的动作修改历史记录。
        boolean cancel = contains(text, "取消", "不去了", "不去出差", "作废");
        boolean retract = contains(text, "不再喜欢", "不喜欢了", "不喜欢喝", "不爱喝了");
        boolean complete = contains(text, "已经完成", "已完成", "顺利完成", "已经结束", "结束了", "已结束");
        boolean update = contains(text, "改到", "改为", "改成", "调整到", "调整为", "挪到", "推迟到", "提前到", "变更为");
        boolean restore = contains(text, "重新喜欢", "又喜欢上", "又开始喜欢");
        // 模型建议新增但原文明确表达了变更时，先纠正为对应动作，再继续执行保守校验。
        if ("ADD".equals(operation)) {
            if ("EVENT".equals(type) && cancel) operation = "CANCEL";
            else if ("EVENT".equals(type) && update) operation = "UPDATE";
            else if ("EVENT".equals(type) && complete) operation = "COMPLETE";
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

    /**
     * 识别假设、考虑、计划以及“不取消”“未改”等不应立即执行变更的表达。
     *
     * @param text 用户原话
     * @return 原话包含不确定或否定表达时为 true
     */
    static boolean uncertain(String text) {
        return contains(
                text, "如果", "假如", "假设", "要是", "也许", "可能", "考虑取消", "考虑改", "计划取消", "准备取消", "打算取消",
                "打算改", "不取消", "不会取消", "未取消", "暂不取消", "没有取消", "没取消", "不要取消", "不改", "没改", "未改");
    }

    /**
     * 识别“那趟”“那件事”“它取消”等明确指代表达，供后续事件关联使用。
     *
     * @param text 用户原话，可为空
     * @return 包含已支持的指代词时为 true
     */
    static boolean hasReference(String text) {
        return text != null
                && contains(
                        text, "那趟", "这趟", "那次", "这次", "那场", "这场", "那个行程", "这个行程", "这次行程", "那个出差",
                        "那件事", "这件事", "它改", "它取消");
    }

    /**
     * 判断文本是否包含出差、会议、航班等已配置的事件类别词。
     *
     * @param text 待检查的用户消息，可为空
     * @return 至少命中一个事件类别词时为 true
     */
    static boolean mentionsEvent(String text) {
        return text != null
                && contains(text, "出差", "行程", "旅行", "旅游", "航班", "会议", "聚会", "面试", "婚礼", "机票");
    }

    /**
     * 检查候选目标是否是原文中的明确片段，排除过短、过长及“行程”等泛化词。
     *
     * @param source 用户原文
     * @param target 模型或规则提出的目标片段
     * @return 目标长度为 2～80、出现在原文且不是泛化词时为 true
     */
    static boolean validTarget(String source, String target) {
        return target != null
                && target.length() >= 2
                && target.length() <= 80
                && source.contains(target)
                && !GENERIC.contains(target);
    }

    /**
     * 校验用户当前描述中的已知事件类别是否也出现在候选旧事件中。
     *
     * @param previous 候选旧事件文本
     * @param current 当前用户消息
     * @return 当前消息命中的类别均在旧事件中出现时为 true
     */
    static boolean compatibleEvent(String previous, String current) {
        for (String kind : new String[] {"出差", "旅游", "旅行", "会议", "航班", "机票", "婚礼", "聚会", "面试"})
            if (current.contains(kind) && !previous.contains(kind)) return false;
        return true;
    }

    /**
     * 判断文本是否包含任意给定词语。
     *
     * @param text 用户原话
     * @param values 待匹配的关键词
     * @return 至少命中一个关键词时为 true
     */
    private static boolean contains(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }
}
