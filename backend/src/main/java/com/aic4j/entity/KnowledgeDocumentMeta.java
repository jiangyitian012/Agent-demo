package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 知识库独立持久化模型。 */
@TableName("aic4j_kb_document")
public class KnowledgeDocumentMeta {
    @TableId(type = IdType.INPUT)
    public Long id;

    public String documentCode;
    public String sourceType;
    public String sourceUri;
    public String language;
    public String status;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long currentVersionId;

    public String remark;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
