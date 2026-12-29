package com.aic4j.mapper;

import com.aic4j.entity.GraphPolicy;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 按智能体主键读写图策略，租户条件由 MyBatis-Plus 统一追加。 */
@Mapper
public interface GraphPolicyMapper extends BaseMapper<GraphPolicy> {}
