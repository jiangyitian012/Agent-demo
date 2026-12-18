package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆语义索引是可重建的派生数据。 */
@TableName("aic4j_memory_vector")
public class MemoryVector {
    @TableId(type = IdType.INPUT)
    public Long id;

    public Long modelId;
    public String contentHash;
    public Integer dimension;
    public String vectorJson;
    public LocalDateTime updatedAt;
}
