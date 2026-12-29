package com.aic4j.mapper;
import com.aic4j.entity.RbacInitialization;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
/**
 * 租户授权初始化状态访问。
 * 租户权限初始化记录，防止重启时重复授权；对应实体 RbacInitialization、数据表 aic4j_rbac_init。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface RbacInitializationMapper extends BaseMapper<RbacInitialization> {}
