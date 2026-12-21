package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 菜单或接口权限的注册项；编码和归属平面不可由前端伪造。 */
@TableName("aic4j_permission_catalog")
public class PermissionDefinition {
    @TableId(type = IdType.INPUT) public String code;
    public String label;
    public String plane;
    public String kind;
    public String groupName;
    public Boolean enabled;
    public Integer sortOrder;
}
