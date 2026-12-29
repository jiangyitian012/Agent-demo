package com.aic4j.mapper;
import com.aic4j.entity.SkillPermissionInitialization;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
/**
 * 技能权限初始化标记持久化。
 * 技能权限迁移标记，防止重启时恢复被撤销的授权；对应实体 SkillPermissionInitialization、数据表 aic4j_skill_permission_init。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper public interface SkillPermissionInitializationMapper extends BaseMapper<SkillPermissionInitialization> {}
