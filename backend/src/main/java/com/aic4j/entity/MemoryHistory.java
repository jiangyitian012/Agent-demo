package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆库独立持久化模型。 */
@TableName("aic4j_memory_history")
public class MemoryHistory {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long libraryId;
    public Long entryId;
    public String operation;
    public String previousContent;
    public String previousEventTime;
    public String previousEventState;
    public String sourceId;
    public LocalDateTime createdAt;
}
