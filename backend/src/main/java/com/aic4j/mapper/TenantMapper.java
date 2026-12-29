package com.aic4j.mapper;

import com.aic4j.entity.Tenant;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 租户主数据访问。
 * 租户主数据，停用时保留原有数据；对应实体 Tenant、数据表 aic4j_tenant。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface TenantMapper extends BaseMapper<Tenant> {}
