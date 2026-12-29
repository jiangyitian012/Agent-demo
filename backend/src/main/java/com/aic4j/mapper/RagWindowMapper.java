package com.aic4j.mapper;

import com.aic4j.entity.RagWindow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/** 读写当前租户的第三方行列授权，统一由租户拦截器补充 tenant_id。 */
public interface RagWindowMapper extends BaseMapper<RagWindow> {}
