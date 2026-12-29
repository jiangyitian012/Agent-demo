package com.aic4j.mapper;

import com.aic4j.entity.AgentOptions;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 智能体可选配置的数据访问。
 * 智能体运行选项表，保存对话轮数和语音能力配置；对应实体 AgentOptions、数据表 aic4j_agent_options。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface AgentOptionsMapper extends BaseMapper<AgentOptions> {}
