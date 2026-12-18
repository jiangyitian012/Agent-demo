package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;

/** 事件变更前的日期范围。 */
@TableName("aic4j_memory_history_event")
public class MemoryHistoryEvent {
    @TableId(type = IdType.INPUT)
    public Long id;

    public LocalDate previousStartDate;
    public LocalDate previousEndDate;
}
