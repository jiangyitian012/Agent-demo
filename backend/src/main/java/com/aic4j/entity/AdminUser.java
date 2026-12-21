package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 平台或租户管理账号；密码只存自适应哈希。 */
@TableName("aic4j_admin_user")
public class AdminUser {
    @TableId(type = IdType.AUTO) public Long id;
    public Long tenantId;
    public String username;
    public String passwordHash;
    public String roleName;
    public Boolean enabled;
    public Boolean mustChangePassword;
    public Integer credentialVersion;
    public Integer failedAttempts;
    @TableField(updateStrategy = FieldStrategy.ALWAYS) public LocalDateTime lockedUntil;
    public LocalDateTime createdAt;
}
