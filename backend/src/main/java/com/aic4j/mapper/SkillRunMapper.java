package com.aic4j.mapper;
import com.aic4j.entity.SkillRun;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能运行审计持久化。
 * 技能运行审计表，记录命中版本、授权主体摘要和运行结果；对应实体 SkillRun、数据表 aic4j_skill_run。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillRunMapper extends BaseMapper<SkillRun> {}
