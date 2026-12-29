package com.aic4j.mapper;

import com.aic4j.entity.AgentPlugin;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 自定义工具配置数据访问。
 * 智能体自定义工具挂载配置表；对应实体 AgentPlugin、数据表 aic4j_agent_plugin。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface AgentPluginMapper extends BaseMapper<AgentPlugin> {}
