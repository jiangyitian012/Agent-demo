package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 每个记忆库独立决定是否启用语义检索。 */
@TableName("aic4j_memory_semantic_config")
public class MemorySemanticConfig {
    /** 关联的记忆库 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 向量化（Embedding）模型配置 ID。 */
    public Long embeddingModelId;
    /** 重排序（Rerank）模型配置 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long rerankModelId;
    /** 启用状态：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
}
