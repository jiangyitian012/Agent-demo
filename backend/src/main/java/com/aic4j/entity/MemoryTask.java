package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆库独立持久化模型。 */
@TableName("aic4j_memory_task")
public class MemoryTask {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long libraryId;
    public Long agentId;
    public Long ruleId;
    public String userKey;
    public String sourceId;
    public String status;
    public Integer attemptCount;
    public Integer resultCount;
    public String errorCode;
    public String payloadCipher;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
    public LocalDateTime expiresAt;
}
