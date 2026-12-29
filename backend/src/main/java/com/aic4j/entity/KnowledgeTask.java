package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识索引任务表，保存索引进度、状态和重试信息。
 * 对应数据库表 aic4j_kb_task，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_task")
public class KnowledgeTask {
    /** 知识索引任务主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的知识库 ID。 */
    public Long knowledgeId;
    /** 关联的知识文档 ID。 */
    public Long documentId;
    /** 关联的知识文档版本 ID。 */
    public Long versionId;
    /** 索引任务类型：UPSERT_VECTOR=新增或更新向量索引；NULL=未设置。 */
    public String taskType;
    /** 索引任务状态：PENDING=待处理，CLAIMED=处理中，SUCCEEDED=已完成，FAILED_RETRYING=等待重试，QUARANTINED=失败隔离，SUPERSEDED=已失效；NULL=未设置。 */
    public String status;
    /** 知识索引任务重试次数；NULL=未设置。 */
    public Integer retryCount;
    /** 最近一次索引失败的错误码，例如 INDEX_FAILED=索引失败；NULL=未设置。 */
    public String lastErrorCode;
    /** 索引任务计划处理的总条数；NULL=未设置。 */
    public Integer total;
    /** 已完成的索引条数；NULL=未设置。 */
    public Integer done;
    /** 待处理任务可执行时间；处理中用于记录领取时间；NULL=未设置。 */
    public LocalDateTime availableAt;
    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
}
