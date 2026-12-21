package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 平台或租户角色，平台角色不能用于租户账号。 */
@TableName("aic4j_rbac_role")
public class PermissionRole {
    @TableId(type = IdType.AUTO) public Long id;
    public Long tenantId;
    public String code;
    public String name;
    public String description;
    public Boolean builtin;
    public Boolean enabled;
    public LocalDateTime createdAt;
}
