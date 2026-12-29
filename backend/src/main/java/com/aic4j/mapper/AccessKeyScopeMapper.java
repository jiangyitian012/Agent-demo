package com.aic4j.mapper;

import com.aic4j.entity.AccessKeyScope;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 接入凭据命名空间映射。
 * 接入凭据与接入方命名空间映射表；对应实体 AccessKeyScope、数据表 aic4j_access_key_scope。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface AccessKeyScopeMapper extends BaseMapper<AccessKeyScope> {}
