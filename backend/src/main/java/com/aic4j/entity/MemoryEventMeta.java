package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 事件的解析日期及最后一次来源时间。 */
@TableName("aic4j_memory_event")
public class MemoryEventMeta {
    @TableId(type = IdType.INPUT)
    public Long id;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public LocalDate startDate;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public LocalDate endDate;

    public String precisionName;
    public String timezoneName;
    public LocalDateTime lastSourceAt;
    public Long lastSourceTaskId;
}
