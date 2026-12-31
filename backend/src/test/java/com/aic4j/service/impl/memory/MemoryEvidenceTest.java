package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** 模型不得把猜测、凭据或不在用户原话中的内容写入长期记忆。 */
class MemoryEvidenceTest {
    /**
     * 验证记忆证据必须来自明确原话，并排除规则识别的敏感信息。
     */
    @Test
    void acceptsOnlyExplicitNonSensitiveEvidence() {
        assertTrue(MemoryEvidence.accepts("我喜欢喝乌龙茶", "喜欢喝乌龙茶"));
        assertFalse(MemoryEvidence.accepts("我喜欢喝乌龙茶", "用户喜欢喝乌龙茶"));
        assertFalse(MemoryEvidence.accepts("如果我喜欢咖啡呢", "喜欢咖啡"));
        assertFalse(MemoryEvidence.accepts("我不喜欢喝咖啡", "喜欢喝咖啡"));
        assertFalse(MemoryEvidence.accepts("我的密码是测试123", "测试123"));
    }

    /** 画像和事实即使被模型截短，也保留整条原话及其中的限定和指代。 */
    @Test
    void profileKeepsCompleteSourceRatherThanAnUnqualifiedSubstring() {
        assertEquals("我平常喜欢吃重辣、多麻的川菜食品",
                MemoryEvidence.statementSource("我平常喜欢吃重辣、多麻的川菜食品", "喜欢吃重辣"));
        assertEquals("我不太喜欢吃香菜", MemoryEvidence.statementSource("我不太喜欢吃香菜", "喜欢吃香菜"));
        assertEquals("我可能不太喜欢喝碳酸饮料", MemoryEvidence.statementSource("我可能不太喜欢喝碳酸饮料", "喜欢喝碳酸饮料"));
        assertEquals("I don't really like cilantro.",
                MemoryEvidence.statementSource("I don't really like cilantro.", "like cilantro"));
        assertEquals("香菜？我不太喜欢它。", MemoryEvidence.statementSource("香菜？我不太喜欢它。", "喜欢它"));
        assertNull(MemoryEvidence.statementSource("我不太喜欢香菜", "我喜欢香菜"));
        assertNull(MemoryEvidence.statementSource("我的密码是测试123", "测试123"));
        assertNull(MemoryEvidence.statementSource("长".repeat(1001), "长"));
    }

    /** 事实规则可以接纳画像性质的事实，但不能接纳技能类型。 */
    @Test
    void factRuleAcceptsProfileClassificationWithoutAcceptingSkills() throws Exception {
        ObjectMapper json = new ObjectMapper();
        assertTrue(MemoryEvidence.matchesRule("FACT", json.readTree("{\"type\":\"PROFILE\"}"), "我不喜欢喝咖啡"));
        assertTrue(MemoryEvidence.matchesRule("FACT", json.readTree("{\"type\":\"EVENT\"}"), "我下周旅行"));
        assertFalse(MemoryEvidence.matchesRule("FACT", json.readTree("{\"type\":\"SKILL\"}"), "我不喜欢喝咖啡"));
        assertFalse(MemoryEvidence.matchesRule("PROFILE", json.readTree("{\"type\":\"FACT\"}"), "我不喜欢喝咖啡"));
    }

    /**
     * 验证自动抽取技能记忆时，类型必须匹配且原话包含明确可复用方法。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void automaticSkillMustBeATypeMatchedExplicitReusableMethod() throws Exception {
        ObjectMapper json = new ObjectMapper();
        assertFalse(MemoryEvidence.matchesRule("SKILL", json.readTree("{\"type\":\"PROFILE\",\"name\":\"川菜\",\"hasReusableMethod\":true}"), "我喜欢川菜"));
        assertFalse(MemoryEvidence.matchesRule("SKILL", json.readTree("{\"type\":\"SKILL\",\"name\":\"川菜\",\"hasReusableMethod\":false}"), "我喜欢川菜"));
        assertFalse(MemoryEvidence.matchesRule("SKILL", json.readTree("{\"type\":\"SKILL\",\"name\":\"凭空添加\",\"hasReusableMethod\":true}"), "我喜欢川菜"));
        assertTrue(MemoryEvidence.matchesRule("SKILL", json.readTree("{\"type\":\"SKILL\",\"name\":\"预热锅\",\"hasReusableMethod\":true}"), "我做菜时习惯先预热锅再煎"));
    }
}
