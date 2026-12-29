package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 旧记忆库扩展信息，保留原有主键和记录。 */
@TableName("aic4j_memory_library_meta")
public class MemoryLibraryMeta {
    /** 关联的记忆库 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
}
