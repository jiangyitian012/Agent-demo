package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 知识文档表，保存文档正文及所属知识库。
 * 对应数据库表 ai_document，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("ai_document")
public class Document {
    /** 知识文档主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的知识库 ID。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long knowledgeId;

    /** 知识文档名称。 */
    public String name;
    /** 知识文档原始文本内容。 */
    public String content;
}
