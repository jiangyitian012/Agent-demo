package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 记忆库基础信息表，保存记忆库名称和描述。
 * 对应数据库表 ai_memory_library，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("ai_memory_library")
public class MemoryLibrary {
    /** 记忆库主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 记忆库名称。 */
    public String name;

    /** 说明和描述；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String description;
}
