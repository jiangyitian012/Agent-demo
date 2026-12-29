package com.aic4j.mapper;
import com.aic4j.entity.AgentSkill;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 智能体技能挂载持久化。
 * 智能体技能挂载表，控制技能版本、触发方式和优先级；对应实体 AgentSkill、数据表 aic4j_agent_skill。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface AgentSkillMapper extends BaseMapper<AgentSkill> {}
