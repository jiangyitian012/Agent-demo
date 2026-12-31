package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 指代只在同一实体已有候选中解析，存在歧义时不猜测。 */
class MemoryReferenceResolverTest {
    private final MemoryReferenceResolver.Candidate hangzhou =
            new MemoryReferenceResolver.Candidate(1L, true, List.of("下周三去杭州出差"));
    private final MemoryReferenceResolver.Candidate beijing =
            new MemoryReferenceResolver.Candidate(2L, true, List.of("下周四去北京出差"));

    /**
     * 验证事件指代优先匹配近期消息，并跳过无关轮次。
     */
    @Test
    void resolvesRecentAndSkipsUnrelatedTurn() {
        assertEquals(
                1L,
                MemoryReferenceResolver.resolve(
                        List.of("我下周三去杭州出差", "天气怎么样"), List.of(hangzhou, beijing), false));
        assertTrue(MemoryChange.hasReference("那趟改到下周五"));
    }

    /**
     * 验证近期消息匹配多个事件或未匹配事件时不继续猜测。
     */
    @Test
    void ambiguityAndUnmatchedRecentEventPreventGuessing() {
        assertNull(
                MemoryReferenceResolver.resolve(
                        List.of("下周三去杭州出差，下周四去北京出差"), List.of(hangzhou, beijing), true));
        assertNull(
                MemoryReferenceResolver.resolve(
                        List.of("下周三去杭州出差", "上海还有会议"), List.of(hangzhou), true));
        assertNull(MemoryReferenceResolver.resolve(List.of(), List.of(hangzhou, beijing), true));
    }

    /**
     * 验证跨会话解析需要允许该方式且只有一个计划事件。
     */
    @Test
    void crossSessionRequiresAuthorizationAndOnePlan() {
        assertEquals(1L, MemoryReferenceResolver.resolve(List.of(), List.of(hangzhou), true));
        assertNull(MemoryReferenceResolver.resolve(List.of(), List.of(hangzhou), false));
        assertNull(
                MemoryReferenceResolver.resolve(
                        List.of(),
                        List.of(
                                new MemoryReferenceResolver.Candidate(
                                        3L, false, List.of("上周去杭州出差"))),
                        true));
    }

    /**
     * 验证已有变更记录时仍可通过原始事件内容匹配目标。
     */
    @Test
    void findsOriginalAfterPreviousChange() {
        MemoryReferenceResolver.Candidate changed =
                new MemoryReferenceResolver.Candidate(
                        1L, true, List.of("原事件：下周三去杭州出差；最新变更：那趟改到下周五"));
        assertEquals(
                1L, MemoryReferenceResolver.resolve(List.of("我下周三去杭州出差"), List.of(changed), false));
    }
}
