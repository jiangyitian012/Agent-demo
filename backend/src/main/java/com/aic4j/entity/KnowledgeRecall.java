package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 知识库独立持久化模型。 */
@TableName("aic4j_kb_recall")
public class KnowledgeRecall {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long knowledgeId;
    public String requestId;
    public String queryText;
    public Integer topK;
    public Integer hitCount;
    public Long latencyMs;
    public String resultStatus;
    public String recallMode;
    public String degradeReason;
    public LocalDateTime createdAt;
}
