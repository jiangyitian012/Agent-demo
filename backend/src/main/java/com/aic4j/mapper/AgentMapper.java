package com.aic4j.mapper;

import com.aic4j.entity.Agent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

/** 使用 MyBatis-Plus 的基础数据访问接口。 */
public interface AgentMapper extends BaseMapper<Agent> {
    /** 统计仍在使用指定模型的智能体数量。 */
    long countByProviderAndModel(@Param("provider") String provider, @Param("model") String model);
}
