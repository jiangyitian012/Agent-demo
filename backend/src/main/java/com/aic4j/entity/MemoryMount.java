package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 记忆库独立持久化模型。 */
@TableName("aic4j_memory_mount")
public class MemoryMount {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long agentId;
    public Long libraryId;
    public String accessMode;
    public String usageHint;
    public String ruleIdsJson;
    public String entityIdField;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String defaultEntityId;
}
