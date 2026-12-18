package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 模型不得把猜测、凭据或不在用户原话中的内容写入长期记忆。 */
class MemoryEvidenceTest {
    @Test
    void acceptsOnlyExplicitNonSensitiveEvidence() {
        assertTrue(MemoryEvidence.accepts("我喜欢喝乌龙茶", "喜欢喝乌龙茶"));
        assertFalse(MemoryEvidence.accepts("我喜欢喝乌龙茶", "用户喜欢喝乌龙茶"));
        assertFalse(MemoryEvidence.accepts("如果我喜欢咖啡呢", "喜欢咖啡"));
        assertFalse(MemoryEvidence.accepts("我不喜欢喝咖啡", "喜欢喝咖啡"));
        assertFalse(MemoryEvidence.accepts("我的密码是测试123", "测试123"));
    }
}
