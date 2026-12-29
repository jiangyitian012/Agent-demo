package com.aic4j.mapper;

import com.aic4j.entity.AdminUser;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 账号认证与成员管理访问。
 * 平台与租户管理账号，保存密码哈希及凭据状态；对应实体 AdminUser、数据表 aic4j_admin_user。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface AdminUserMapper extends BaseMapper<AdminUser> {}
