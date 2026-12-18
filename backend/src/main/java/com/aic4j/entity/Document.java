package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 独立 AI 中台的数据模型。 */
@TableName("ai_document")
public class Document {
    @TableId(type = IdType.AUTO)
    public Long id;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long knowledgeId;

    public String name;
    public String content;
}
