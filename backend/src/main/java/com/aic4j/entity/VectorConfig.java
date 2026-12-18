package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 检索能力的独立配置。 */
@TableName("aic4j_vector_config")
public class VectorConfig {
    @TableId(type = IdType.INPUT)
    public Long id;

    public String name;
    public String baseUrl;
    public String tokenCiphertext;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
