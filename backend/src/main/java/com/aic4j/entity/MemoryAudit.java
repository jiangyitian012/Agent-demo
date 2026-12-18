package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆库独立持久化模型。 */
@TableName("aic4j_memory_audit")
public class MemoryAudit {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long libraryId;
    public Long entryId;
    public Long ruleId;
    public String subjectRef;
    public Long agentId;
    public String sourceId;
    public String type;
    public String action;
    public String beforeStatus;
    public String afterStatus;
    public String actorKind;
    public LocalDateTime createdAt;
}
