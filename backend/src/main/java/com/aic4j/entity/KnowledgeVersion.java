package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 知识库独立持久化模型。 */
@TableName("aic4j_kb_version")
public class KnowledgeVersion {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long knowledgeId;
    public Long documentId;
    public String versionNo;
    public String chunkStrategy;
    public Integer chunkCount;
    public String publishStatus;
    public String vectorStatus;
    public String actionReason;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
