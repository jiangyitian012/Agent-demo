package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆库独立持久化模型。 */
@TableName("aic4j_memory_rule")
public class MemoryRule {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long libraryId;
    public String type;
    public String name;
    public String description;
    public String instruction;
    public Boolean autoUpdate;
    public Integer ttlDays;
    public String extractionMode;
    public String fieldsJson;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
