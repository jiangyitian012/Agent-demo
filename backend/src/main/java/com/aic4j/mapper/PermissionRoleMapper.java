package com.aic4j.mapper;
import com.aic4j.entity.PermissionRole;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
/**
 * 角色数据访问。
 * 平台或租户自定义角色；对应实体 PermissionRole、数据表 aic4j_rbac_role。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface PermissionRoleMapper extends BaseMapper<PermissionRole> {}
