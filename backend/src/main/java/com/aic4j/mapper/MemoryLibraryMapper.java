package com.aic4j.mapper;

import com.aic4j.entity.MemoryLibrary;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 使用 MyBatis-Plus 的基础数据访问接口。
 * 记忆库基础信息表，保存记忆库名称和描述；对应实体 MemoryLibrary、数据表 ai_memory_library。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface MemoryLibraryMapper extends BaseMapper<MemoryLibrary> {}
