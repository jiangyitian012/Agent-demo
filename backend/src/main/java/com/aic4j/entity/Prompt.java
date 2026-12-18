package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 独立 AI 中台的数据模型。 */
@TableName("ai_prompt")
public class Prompt {
    @TableId(type = IdType.AUTO)
    public Long id;

    public String name;
    public String content;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String description;
}
