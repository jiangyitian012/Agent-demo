package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记录历史记忆的来源、目标和操作者，重复提交保持幂等。 */
@TableName("aic4j_memory_migration")
public class MemoryMigration {
    @TableId(type = IdType.AUTO) public Long id;
    public Long sourceEntryId;
    public Long targetTenantId;
    public Long targetLibraryId;
    public Long targetEntryId;
    public String targetSubject;
    public Long operatorId;
    public LocalDateTime createdAt;
}
