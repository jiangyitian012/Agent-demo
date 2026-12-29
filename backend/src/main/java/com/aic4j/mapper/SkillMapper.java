package com.aic4j.mapper;
import com.aic4j.entity.Skill;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能基础信息持久化。
 * 技能库基础信息表，按租户保存可复用技能；对应实体 Skill、数据表 aic4j_skill。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillMapper extends BaseMapper<Skill> {}
