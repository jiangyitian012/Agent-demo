package com.aic4j.mapper;
import com.aic4j.entity.UserRole;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
/**
 * 成员角色访问。
 * 管理账号与角色的租户内关联；对应实体 UserRole、数据表 aic4j_rbac_user_role。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface UserRoleMapper extends BaseMapper<UserRole> {}
