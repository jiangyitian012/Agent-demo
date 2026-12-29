package com.aic4j.mapper;
import com.aic4j.entity.SkillEvaluation;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能测试评估结果持久化。
 * 技能测试评估记录表，保存用例、版本、结果和耗时；对应实体 SkillEvaluation、数据表 aic4j_skill_evaluation。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillEvaluationMapper extends BaseMapper<SkillEvaluation> {}
