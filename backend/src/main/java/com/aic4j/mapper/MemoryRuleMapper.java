package com.aic4j.mapper;

import com.aic4j.entity.MemoryRule;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库数据访问。
 * 记忆规则表，保存事实、事件、画像和技能的抽取规则；对应实体 MemoryRule、数据表 aic4j_memory_rule。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryRuleMapper extends BaseMapper<MemoryRule> {}
