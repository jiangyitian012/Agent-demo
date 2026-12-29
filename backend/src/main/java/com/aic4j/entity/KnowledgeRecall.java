package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识召回记录表，记录查询、命中数、耗时和降级原因。
 * 对应数据库表 aic4j_kb_recall，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_recall")
public class KnowledgeRecall {
    /** 知识召回记录主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的知识库 ID。 */
    public Long knowledgeId;
    /** 本次召回请求的唯一标识；NULL=未设置。 */
    public String requestId;
    /** 召回时输入的查询文本。 */
    public String queryText;
    /** 召回或重排序最终返回的最大条数；NULL=未设置。 */
    public Integer topK;
    /** 本次召回命中的分片数量；NULL=未设置。 */
    public Integer hitCount;
    /** 执行耗时，单位毫秒；NULL=未设置。 */
    public Long latencyMs;
    /** 召回结果：HIT=命中，NO_HIT=未命中，FAILED=失败；NULL=未设置。 */
    public String resultStatus;
    /** 召回模式：HYBRID=向量和文本混合，MILVUS=向量召回，SQL_FALLBACK=SQL 文本降级，FAILED=失败；NULL=未设置。 */
    public String recallMode;
    /** 召回降级或失败的原因；NULL=未设置。 */
    public String degradeReason;
    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
}
