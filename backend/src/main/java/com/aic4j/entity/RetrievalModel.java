package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 检索能力的独立配置。 */
@TableName("aic4j_retrieval_model")
public class RetrievalModel {
    @TableId(type = IdType.AUTO)
    public Long id;

    public String name;
    public String modelType;
    public String provider;
    public String model;
    public String baseUrl;
    public Integer dimension;
    public String keyCiphertext;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
