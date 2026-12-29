package com.aic4j.mapper;
import com.aic4j.entity.SkillTestCase;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能测试用例持久化。
 * 技能测试用例表，供调试和回归评估使用；对应实体 SkillTestCase、数据表 aic4j_skill_test_case。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillTestCaseMapper extends BaseMapper<SkillTestCase> {}
