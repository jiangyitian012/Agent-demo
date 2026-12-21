package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 管理端会话，以令牌哈希作为主键。 */
@TableName("aic4j_admin_session")
public class AdminSession {
    @TableId(type = IdType.INPUT) public String id;
    public Long userId;
    public Integer credentialVersion;
    public Long workspaceTenantId;
    public String csrfToken;
    public LocalDateTime expiresAt;
    public LocalDateTime createdAt;
}
