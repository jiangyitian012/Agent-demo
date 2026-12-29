package com.aic4j.mapper;
import com.aic4j.entity.SkillReview;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能审核轨迹持久化。
 * 技能版本审核记录表，保存提交、通过和驳回的操作轨迹；对应实体 SkillReview、数据表 aic4j_skill_review。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillReviewMapper extends BaseMapper<SkillReview> {}
