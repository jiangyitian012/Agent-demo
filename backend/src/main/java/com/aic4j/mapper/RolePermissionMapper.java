package com.aic4j.mapper;
import com.aic4j.entity.RolePermission;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
/**
 * 角色权限访问。
 * 角色与菜单或接口权限的授权关系；对应实体 RolePermission、数据表 aic4j_rbac_role_permission。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface RolePermissionMapper extends BaseMapper<RolePermission> {}
