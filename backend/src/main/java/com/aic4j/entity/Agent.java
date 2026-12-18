package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 独立 AI 中台的数据模型。 */
@TableName("ai_agent")
public class Agent {
    @TableId(type = IdType.AUTO)
    public Long id;

    public String name;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String description;

    public String provider;
    public String model;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long promptId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long knowledgeId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long memoryLibraryId;
}
