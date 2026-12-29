package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 平台或租户角色，平台角色不能用于租户账号。 */
@TableName("aic4j_rbac_role")
public class PermissionRole {
    /** 角色主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属范围 ID；0=平台角色，其他值=对应租户 ID。 */
    public Long tenantId;
    /** 角色唯一编码；member-default=默认成员，role_ 前缀=自定义角色。 */
    public String code;
    /** 角色名称。 */
    public String name;
    /** 说明和描述；NULL=未设置。 */
    public String description;
    /** 角色是否内置：1=系统内置，0=自定义；默认 0。 */
    public Boolean builtin;
    /** 启用状态：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
