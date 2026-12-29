package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 检索能力的独立配置。 */
@TableName("aic4j_retrieval_model")
public class RetrievalModel {
    /** 检索模型配置主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 检索模型配置名称。 */
    public String name;
    /** 检索模型类型：EMBEDDING=向量化，RERANK=重排序。 */
    public String modelType;
    /** 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼。 */
    public String provider;
    /** 厂商提供的模型标识或名称。 */
    public String model;
    /** 服务连接地址。 */
    public String baseUrl;
    /** 向量维度；NULL=未设置。 */
    public Integer dimension;
    /** 加密保存的模型 API 密钥。 */
    public String keyCiphertext;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
}
