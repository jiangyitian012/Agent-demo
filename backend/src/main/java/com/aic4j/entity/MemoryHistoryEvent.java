package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;

/** 事件变更前的日期范围。 */
@TableName("aic4j_memory_history_event")
public class MemoryHistoryEvent {
    /** 关联的记忆变更历史 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 变更前的事件开始日期；NULL=未设置。 */
    public LocalDate previousStartDate;
    /** 变更前的事件结束日期（右边界）；NULL=未设置。 */
    public LocalDate previousEndDate;
}
