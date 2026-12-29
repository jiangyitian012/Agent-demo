package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 按租户、第三方凭据和发布版本维护全文与统计两项独立授权。 */
@TableName("aic4j_rag_grant")
public class RagGrant {
    /** 授权主键。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 操作账号所在租户，不能从请求体赋值。 */
    public Long tenantId;
    /** 实际接入凭据，不能用共享身份空间代替。 */
    public Long keyId;
    /** 已授权的文档版本。 */
    public Long versionId;
    /** 是否允许召回全文，可能包含表格原文及标识符。 */
    public Boolean allowText;
    /** 是否允许受限的全量统计。 */
    public Boolean allowStats;
    /** 最近更新授权的成员。 */
    public Long updatedBy;
    /** 用于审计最近一次授权变更的时间。 */
    public LocalDateTime updatedAt;
}
