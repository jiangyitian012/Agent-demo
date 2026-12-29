package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记录历史记忆的来源、目标和操作者，重复提交保持幂等。 */
@TableName("aic4j_memory_migration")
public class MemoryMigration {
    /** 记忆迁移记录主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 历史迁移的原记忆条目 ID。 */
    public Long sourceEntryId;
    /** 管理操作或历史迁移的目标租户 ID。 */
    public Long targetTenantId;
    /** 历史迁移的目标记忆库 ID。 */
    public Long targetLibraryId;
    /** 历史迁移后生成的目标记忆条目 ID。 */
    public Long targetEntryId;
    /** 历史迁移的目标实体标识。 */
    public String targetSubject;
    /** 执行管理操作的账号 ID。 */
    public Long operatorId;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
