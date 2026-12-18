package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 知识库独立持久化模型。 */
@TableName("aic4j_kb_settings")
public class KnowledgeSettings {
    @TableId(type = IdType.INPUT)
    public Long id;

    public String knowledgeCode;
    public String businessScope;
    public String chunkStrategy;
    public String status;
    public String remark;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long vectorInstanceId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long embeddingModelId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long rerankModelId;

    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
