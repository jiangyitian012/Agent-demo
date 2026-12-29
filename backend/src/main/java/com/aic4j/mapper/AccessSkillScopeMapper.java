package com.aic4j.mapper;
import com.aic4j.entity.AccessSkillScope;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 第三方技能授权持久化。
 * 第三方凭据与技能的授权关系；没有记录时不得使用该技能；对应实体 AccessSkillScope、数据表 aic4j_access_skill_scope。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface AccessSkillScopeMapper extends BaseMapper<AccessSkillScope> {}
