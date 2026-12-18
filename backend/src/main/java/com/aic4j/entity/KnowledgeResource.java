package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 知识库独立持久化模型。 */
@TableName("aic4j_kb_resource")
public class KnowledgeResource {
    @TableId(type = IdType.AUTO)
    public Long id;

    public String originalName;
    public String mimeType;
    public Long fileSize;
    public byte[] content;
    public LocalDateTime createdAt;
}
