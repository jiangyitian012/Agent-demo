package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 角色与菜单或接口权限的关系。 */
@TableName("aic4j_rbac_role_permission")
public class RolePermission {
    @TableId(type = IdType.AUTO) public Long id;
    public Long tenantId;
    public Long roleId;
    public String permissionCode;
}
