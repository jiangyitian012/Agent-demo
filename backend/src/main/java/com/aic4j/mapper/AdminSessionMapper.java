package com.aic4j.mapper;

import com.aic4j.entity.AdminSession;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 管理端会话访问。
 * 管理端会话，仅保存会话令牌哈希；对应实体 AdminSession、数据表 aic4j_admin_session。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface AdminSessionMapper extends BaseMapper<AdminSession> {}
