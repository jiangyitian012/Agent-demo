package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆库独立持久化模型。 */
@TableName("aic4j_memory_detail")
public class MemoryDetail {
    @TableId(type = IdType.INPUT)
    public Long id;

    public Long ruleId;
    public Long agentId;
    public String sourceId;
    public String type;
    public String fieldName;
    public String fieldCode;
    public String status;
    public String eventTime;
    public String eventState;
    public LocalDateTime capturedAt;
    public LocalDateTime expiresAt;
}
