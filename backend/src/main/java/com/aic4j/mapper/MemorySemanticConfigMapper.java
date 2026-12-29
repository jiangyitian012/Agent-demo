package com.aic4j.mapper;

import com.aic4j.entity.MemorySemanticConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆语义配置的数据访问。
 * 记忆语义索引配置表，保存向量模型和启用状态；对应实体 MemorySemanticConfig、数据表 aic4j_memory_semantic_config。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemorySemanticConfigMapper extends BaseMapper<MemorySemanticConfig> {}
