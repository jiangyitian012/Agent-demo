package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** 相对日期应以消息来源时间为基准，模糊日期不猜测。 */
class MemoryEventTimeTest {
    /**
     * 验证明确日期和相对周表达式解析为预期日期范围。
     */
    @Test
    void resolvesExplicitDatesAndWeeks() {
        LocalDateTime anchor = LocalDateTime.of(2026, 12, 18, 10, 0);
        assertEquals(
                LocalDate.of(2026, 12, 19),
                MemoryEventTime.resolve("明天", anchor).orElseThrow().start());
        assertEquals(
                LocalDate.of(2026, 12, 21),
                MemoryEventTime.resolve("下周一", anchor).orElseThrow().start());
        assertEquals(
                LocalDate.of(2026, 12, 28),
                MemoryEventTime.resolve("下周", anchor).orElseThrow().end());
        assertEquals(
                LocalDate.of(2027, 1, 1),
                MemoryEventTime.resolve("2027年1月1日", anchor).orElseThrow().start());
        assertTrue(MemoryEventTime.resolve("下个月某天", anchor).isEmpty());
        assertEquals(
                LocalDate.of(2027, 1, 3),
                MemoryEventTime.resolve("下个月3号", anchor).orElseThrow().start());
        assertEquals(
                LocalDate.of(2026, 12, 28),
                MemoryEventTime.resolve("下下周一", anchor).orElseThrow().start());
        assertEquals(
                LocalDate.of(2027, 1, 4),
                MemoryEventTime.resolve("2027-01-01至2027-01-03", anchor).orElseThrow().end());
        assertTrue(MemoryEventTime.resolve("2027-01-03至2027-01-01", anchor).isEmpty());
        assertTrue(MemoryEventTime.resolve("周五", anchor).isEmpty());
    }
}
