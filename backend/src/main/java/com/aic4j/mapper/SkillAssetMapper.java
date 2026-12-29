package com.aic4j.mapper;
import com.aic4j.entity.SkillAsset;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能资源文件持久化。
 * 技能包资源表，保存参考资料、模板和脚本文件；对应实体 SkillAsset、数据表 aic4j_skill_asset。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillAssetMapper extends BaseMapper<SkillAsset> {}
