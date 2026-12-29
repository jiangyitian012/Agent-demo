package com.aic4j.mapper;

import com.aic4j.entity.MemoryMigration;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 历史记忆迁移审计访问。
 * 历史记忆迁移审计和幂等记录；对应实体 MemoryMigration、数据表 aic4j_memory_migration。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface MemoryMigrationMapper extends BaseMapper<MemoryMigration> {}
