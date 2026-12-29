package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 平台和成员操作审计，不记录密码与凭据。 */
@TableName("aic4j_security_audit")
public class SecurityAudit {
    /** 安全审计记录主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 执行管理操作的账号 ID。 */
    public Long operatorId;
    /** 操作者所属租户 ID；0=平台。 */
    public Long subjectTenantId;
    /** 管理操作或历史迁移的目标租户 ID。 */
    public Long targetTenantId;
    /** 管理操作：TENANT_CREATE=创建租户，TENANT_ENABLE=启用租户，TENANT_DISABLE=停用租户，TENANT_ADMIN_CREATE=创建租户管理员，TENANT_ADMIN_ENABLE=启用租户管理员，TENANT_ADMIN_DISABLE=停用租户管理员，TENANT_ADMIN_PASSWORD_RESET=重置租户管理员密码，USER_CREATE=创建成员，USER_ENABLE=启用成员，USER_DISABLE=停用成员，USER_PASSWORD_RESET=重置成员密码，ROLE_CREATE=创建角色，ROLE_UPDATE=修改角色，ROLE_DELETE=删除角色，ROLE_GRANTS=角色授权，USER_ROLES=分配角色，TENANT_GRANTS=租户授权，PERMISSION_UPDATE=修改权限目录。 */
    public String action;
    /** 管理操作涉及的目标记录 ID；NULL=未设置。 */
    public Long targetId;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
