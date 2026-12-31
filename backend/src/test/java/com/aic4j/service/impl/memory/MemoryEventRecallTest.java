package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEventMeta;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** 时间窗口、事件状态和未关联变更不能混为普通计划。 */
class MemoryEventRecallTest {
    /**
     * 验证事件召回按日期过滤、排除已取消计划，同时保留明确查询的历史事件。
     */
    @Test
    void filtersDateAndCancelledPlansButKeepsSpecificHistory() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 18, 10, 0);
        MemoryDetail detail = new MemoryDetail();
        detail.type = "EVENT";
        detail.status = "ACTIVE";
        detail.eventState = "PLANNED";
        MemoryEventMeta meta = new MemoryEventMeta();
        meta.startDate = LocalDate.of(2026, 12, 23);
        meta.endDate = LocalDate.of(2026, 12, 24);
        meta.precisionName = "DAY";
        assertTrue(MemoryEventRecall.include(detail, meta, "上海会议", "下周有哪些安排", now));
        assertFalse(MemoryEventRecall.include(detail, meta, "上海会议", "这周有哪些安排", now));
        detail.eventState = "CANCELLED";
        assertFalse(MemoryEventRecall.include(detail, meta, "上海会议", "下周有哪些安排", now));
        assertTrue(MemoryEventRecall.include(detail, meta, "上海会议", "上海会议怎么样了", now));
        assertTrue(MemoryEventRecall.include(detail, meta, "上海会议", "取消了哪些会议", now));
        detail.status = "DEFERRED";
        assertTrue(MemoryEventRecall.include(detail, meta, "那趟取消", "这周有什么安排", now));
        assertTrue(MemoryEventRecall.label(detail, meta, "那趟取消").contains("尚未关联"));
    }
}
