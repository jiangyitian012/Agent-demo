package com.aic4j.mapper;
import com.aic4j.entity.PermissionDefinition;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
/**
 * 权限目录访问。
 * 菜单和接口权限目录，权限编码由服务端注册；对应实体 PermissionDefinition、数据表 aic4j_permission_catalog。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface PermissionDefinitionMapper extends BaseMapper<PermissionDefinition> {}
