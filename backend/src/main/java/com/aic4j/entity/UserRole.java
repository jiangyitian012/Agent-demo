package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 账号只能关联同一平面、同一租户内的角色。 */
@TableName("aic4j_rbac_user_role")
public class UserRole {
    /** 用户角色关联主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属范围 ID；0=平台，其他值=对应租户 ID。 */
    public Long tenantId;
    /** 关联的管理账号 ID。 */
    public Long userId;
    /** 关联的角色 ID。 */
    public Long roleId;
}
