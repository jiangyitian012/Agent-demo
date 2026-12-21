package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 平台对租户授予的权限上限。 */
@TableName("aic4j_rbac_tenant_grant")
public class TenantPermissionGrant {
    @TableId(type = IdType.AUTO) public Long id;
    public Long tenantId;
    public String permissionCode;
}
