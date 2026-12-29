package com.aic4j.mapper;

import com.aic4j.entity.SecurityAudit;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 租户管理安全审计访问。
 * 租户与账号管理操作审计；对应实体 SecurityAudit、数据表 aic4j_security_audit。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface SecurityAuditMapper extends BaseMapper<SecurityAudit> {}
