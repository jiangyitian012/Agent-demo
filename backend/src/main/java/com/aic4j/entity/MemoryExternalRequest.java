package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 第三方记忆请求的幂等记录，只保存摘要，不保存请求原文。 */
@TableName("aic4j_memory_external_request")
public class MemoryExternalRequest {
    /** 外部记忆请求 ID。 */
    @TableId(type = IdType.INPUT)
    public String id;

    /** 关联的智能体 ID。 */
    public Long agentId;
    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 记忆所属实体的引用标识。 */
    public String subjectRef;
    /** 幂等键摘要，用于识别重复请求。 */
    public String idempotencyHash;
    /** 请求内容摘要，用于识别幂等请求内容是否一致。 */
    public String payloadHash;
    /** 外部记忆请求状态：PROCESSING=处理中，ACCEPTED=已受理，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增。 */
    public String status;
    /** 任务或请求处理得到的记忆条目数量；默认 0。 */
    public Integer resultCount;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
