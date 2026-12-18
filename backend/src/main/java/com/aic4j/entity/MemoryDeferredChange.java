package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 目标不唯一时暂存的记忆变更。 */
@TableName("aic4j_memory_deferred")
public class MemoryDeferredChange {
    @TableId(type = IdType.INPUT)
    public Long id;

    public String operation;
    public String targetText;
}
