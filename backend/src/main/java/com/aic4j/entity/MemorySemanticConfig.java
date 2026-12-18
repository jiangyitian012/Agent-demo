package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 每个记忆库独立决定是否启用语义检索。 */
@TableName("aic4j_memory_semantic_config")
public class MemorySemanticConfig {
    @TableId(type = IdType.INPUT)
    public Long id;

    public Long embeddingModelId;
    public Boolean enabled;
    public LocalDateTime updatedAt;
}
