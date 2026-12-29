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
    /** 关联的记忆条目 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 事件开始日期；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public LocalDate startDate;

    /** 事件结束日期（时间范围右边界）；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public LocalDate endDate;

    /** 事件日期精度：DAY=具体日期，WEEK=周，RANGE=日期区间；NULL=未设置。 */
    public String precisionName;
    /** 事件日期使用的时区，例如 Asia/Shanghai=中国标准时间；NULL=未设置。 */
    public String timezoneName;
    /** 事件最近一次来源任务时间；NULL=未设置。 */
    public LocalDateTime lastSourceAt;
    /** 事件最近一次来源任务 ID；NULL=未设置。 */
    public Long lastSourceTaskId;
}
