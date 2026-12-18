package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 不能根据模糊目标或未经证实的模型建议执行破坏性变更。 */
class MemoryChangeTest {
    @Test
    void requiresExplicitChangeAndSpecificTarget() {
        assertEquals("CANCEL", MemoryChange.operation("ADD", "取消上海的会议", "EVENT"));
        assertEquals("UPDATE", MemoryChange.operation("UPDATE", "上海会议改到下周一", "EVENT"));
        assertEquals("DEFER", MemoryChange.operation("CANCEL", "我可能取消上海的会议", "EVENT"));
        assertEquals("DEFER", MemoryChange.operation("CANCEL", "上海有个会议", "EVENT"));
        assertTrue(MemoryChange.validTarget("取消上海的会议", "上海"));
        assertFalse(MemoryChange.validTarget("取消这个行程", "行程"));
        assertFalse(MemoryChange.compatibleEvent("上海旅游", "取消上海出差"));
    }
}
