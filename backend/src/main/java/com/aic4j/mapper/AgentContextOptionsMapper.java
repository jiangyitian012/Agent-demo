package com.aic4j.mapper;

import com.aic4j.entity.AgentContextOptions;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 智能体上下文选项的数据访问。
 * 智能体上下文选项表，保存较早对话摘录开关；对应实体 AgentContextOptions、数据表 aic4j_agent_context_options。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface AgentContextOptionsMapper extends BaseMapper<AgentContextOptions> {}
