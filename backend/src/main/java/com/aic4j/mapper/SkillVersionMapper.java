package com.aic4j.mapper;
import com.aic4j.entity.SkillVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能版本持久化。
 * 技能版本表，保存操作说明、触发条件、资源策略和工具授权；对应实体 SkillVersion、数据表 aic4j_skill_version。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillVersionMapper extends BaseMapper<SkillVersion> {}
