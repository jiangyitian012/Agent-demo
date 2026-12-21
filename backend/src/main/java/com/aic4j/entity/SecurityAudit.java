package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 平台和成员操作审计，不记录密码与凭据。 */
@TableName("aic4j_security_audit")
public class SecurityAudit {
    @TableId(type = IdType.AUTO) public Long id;
    public Long operatorId;
    public Long subjectTenantId;
    public Long targetTenantId;
    public String action;
    public Long targetId;
    public LocalDateTime createdAt;
}
