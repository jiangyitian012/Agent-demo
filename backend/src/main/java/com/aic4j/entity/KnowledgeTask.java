package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 知识库独立持久化模型。 */
@TableName("aic4j_kb_task")
public class KnowledgeTask {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long knowledgeId;
    public Long documentId;
    public Long versionId;
    public String taskType;
    public String status;
    public Integer retryCount;
    public String lastErrorCode;
    public Integer total;
    public Integer done;
    public LocalDateTime availableAt;
    public LocalDateTime createdAt;
}
