package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 角色与菜单或接口权限的关系。 */
@TableName("aic4j_rbac_role_permission")
public class RolePermission {
    /** 角色权限关联主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属范围 ID；0=平台，其他值=对应租户 ID。 */
    public Long tenantId;
    /** 关联的角色 ID。 */
    public Long roleId;
    /** 权限编码，关联权限目录；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权。 */
    public String permissionCode;
}
