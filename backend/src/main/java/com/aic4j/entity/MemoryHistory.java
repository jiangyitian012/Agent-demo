package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 记忆变更历史表，保存条目修改前的内容和状态。
 * 对应数据库表 aic4j_memory_history，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_memory_history")
public class MemoryHistory {
    /** 记忆变更历史主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 关联的记忆条目 ID。 */
    public Long entryId;
    /** 历史变更操作：MANUAL_UPDATE=人工修改，CONFIRM=人工确认，UPDATE=更新，CANCEL=取消，COMPLETE=完成，REPLACE=替换。 */
    public String operation;
    /** 变更前的记忆正文；NULL=未设置。 */
    public String previousContent;
    /** 变更前的事件时间原文；NULL=未设置。 */
    public String previousEventTime;
    /** 变更前的事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置。 */
    public String previousEventState;
    /** 来源请求或任务标识；NULL=未设置。 */
    public String sourceId;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
