package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 菜单或接口权限的注册项；编码和归属平面不可由前端伪造。 */
@TableName("aic4j_permission_catalog")
public class PermissionDefinition {
    /** 服务端注册的权限编码；menu=菜单，platform=平台，tenant=租户，tenants=租户管理，graph=图流程，agents=智能体，models=模型，prompts=提示词，knowledge=知识库，memory=记忆库，access=接入凭据，members=成员，roles=角色，permissions=权限，migration=迁移，docs=文档，read=查看，write=维护，recall=召回，run=执行，admin=管理员操作，grant=授权。 */
    @TableId(type = IdType.INPUT) public String code;
    /** 权限展示名称。 */
    public String label;
    /** 权限所属范围：PLATFORM=平台管理，TENANT=租户工作区。 */
    public String plane;
    /** 权限类型：MENU=菜单权限，API=接口权限。 */
    public String kind;
    /** 权限所属分组名称。 */
    public String groupName;
    /** 启用状态：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 权限目录展示排序号，数字越小越靠前；默认 0。 */
    public Integer sortOrder;
}
