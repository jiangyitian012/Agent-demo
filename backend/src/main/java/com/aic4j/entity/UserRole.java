package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 账号只能关联同一平面、同一租户内的角色。 */
@TableName("aic4j_rbac_user_role")
public class UserRole {
    @TableId(type = IdType.AUTO) public Long id;
    public Long tenantId;
    public Long userId;
    public Long roleId;
}
