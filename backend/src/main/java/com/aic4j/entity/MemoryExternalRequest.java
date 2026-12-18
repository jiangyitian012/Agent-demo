package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 第三方记忆请求的幂等记录，只保存摘要，不保存请求原文。 */
@TableName("aic4j_memory_external_request")
public class MemoryExternalRequest {
    @TableId(type = IdType.INPUT)
    public String id;

    public Long agentId;
    public Long libraryId;
    public String subjectRef;
    public String idempotencyHash;
    public String payloadHash;
    public String status;
    public Integer resultCount;
    public LocalDateTime createdAt;
}
