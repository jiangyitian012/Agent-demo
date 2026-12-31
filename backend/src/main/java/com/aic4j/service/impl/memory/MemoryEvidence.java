package com.aic4j.service.impl.memory;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 长期记忆抽取证据校验：检查候选是否来自本轮原话、是否包含不确定表达及敏感信息关键词。
 * 这些规则用于过滤明显不合适的候选，具体允许的记忆类型仍由规则配置决定。
 */
final class MemoryEvidence {
    /**
     * 工具类仅提供静态校验方法，不需要创建实例。
     */
    private MemoryEvidence() {}

    /**
     * 判断候选内容能否作为本轮明确陈述的记忆保存。
     * 除了要求原文证据外，还排除原文中的假设和“可能”等表达，以及紧邻候选内容的否定词。
     *
     * @param source 用户本轮原话
     * @param content 模型抽取的候选记忆文本
     * @return 原文包含候选且通过不确定、否定和敏感信息检查时为 true
     */
    static boolean accepts(String source, String content) {
        if (!hasVerbatimEvidence(source, content)) return false;
        if (source.matches("(?s).*(如果|假设|也许|可能|假如).*")) return false;
        return !source.contains("不" + content);
    }

    /**
     * 为自动抽取的画像和普通事实保留整条原话，避免截取候选片段时丢失否定、程度或指代上下文。
     * 模型仍负责判断是否属于规则以及选择字段；这里只验证候选有原文依据并保证保存的是完整原话。
     * 原话超过记忆长度限制或命中现有敏感内容校验时不保存，不对原话截断或进行语义改写。
     *
     * @param source 用户本轮输入
     * @param candidate 模型提出的原文片段
     * @return 可保存的完整原话；没有有效证据时返回 null
     */
    static String statementSource(String source, String candidate) {
        if (!hasVerbatimEvidence(source, candidate)) return null;
        String complete = source.trim();
        return hasVerbatimEvidence(source, complete) ? complete : null;
    }

    /**
     * 校验抽取类型是否符合当前规则；事实规则允许事件及可作为普通事实的画像候选。
     * 技能候选还必须标记可复用方法，且方法名称需出现在原文中。
     *
     * @param ruleType 当前记忆规则类型
     * @param value 模型返回的候选 JSON 对象
     * @param source 本轮用户原话
     * @return 候选类型和技能证据均满足规则时为 true
     */
    static boolean matchesRule(String ruleType, JsonNode value, String source) {
        if (ruleType == null || value == null || source == null) return false;
        String proposed = value.path("type").asText("");
        if (!(ruleType.equals(proposed) || ("FACT".equals(ruleType)
                && ("EVENT".equals(proposed) || "PROFILE".equals(proposed))))) return false;
        if (!"SKILL".equals(ruleType)) return true;
        String name = value.path("skillName").asText(value.path("name").asText(""));
        return value.path("hasReusableMethod").asBoolean(false) && !name.isBlank()
                && name.length() <= 64 && source.contains(name);
    }

    /**
     * 检查候选是否是用户原话的连续片段，并拒绝原话中包含的已配置敏感信息关键词。
     * 候选不能为空，长度最多为 1000 字符；待确认事件也必须通过此检查。
     *
     * @param source 用户本轮原话
     * @param content 待保存的候选内容
     * @return 候选有原文依据且未命中敏感信息规则时为 true
     */
    static boolean hasVerbatimEvidence(String source, String content) {
        if (source == null
                || content == null
                || content.isBlank()
                || content.length() > 1000
                || !source.contains(content)) return false;
        if (source.matches(
                "(?is).*(api[ _-]?key|密码|口令|身份证|信用卡|secret|token|sk-[a-z0-9._-]{10,}).*"))
            return false;
        return true;
    }
}
