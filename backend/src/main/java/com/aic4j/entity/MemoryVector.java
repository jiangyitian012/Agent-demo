package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记忆语义索引是可重建的派生数据。 */
@TableName("aic4j_memory_vector")
public class MemoryVector {
    /** 关联的记忆条目 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 生成该记忆向量的向量模型配置 ID。 */
    public Long modelId;
    /** 记忆内容摘要，用于判断向量是否需要更新。 */
    public String contentHash;
    /** 向量维度。 */
    public Integer dimension;
    /** 向量数组，JSON 格式。 */
    public String vectorJson;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
}
