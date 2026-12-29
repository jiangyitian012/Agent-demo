package com.aic4j.mapper;
import com.aic4j.entity.TenantPermissionGrant;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
/**
 * 租户授权上限访问。
 * 平台授予租户的菜单和接口权限上限；对应实体 TenantPermissionGrant、数据表 aic4j_rbac_tenant_grant。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface TenantPermissionGrantMapper extends BaseMapper<TenantPermissionGrant> {}
