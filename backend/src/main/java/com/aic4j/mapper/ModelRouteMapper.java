package com.aic4j.mapper;

import com.aic4j.entity.ModelRoute;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 对话模型接入策略表，保存调用引擎、地址与超时策略。 */
@Mapper
public interface ModelRouteMapper extends BaseMapper<ModelRoute> {}
