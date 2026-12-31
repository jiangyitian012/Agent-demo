package com.aic4j.mapper;

import com.aic4j.entity.AccessToolScope;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 第三方工具授权白名单，按租户、接入凭据和工具挂载逐项授权。 */
@Mapper
public interface AccessToolScopeMapper extends BaseMapper<AccessToolScope> {}
