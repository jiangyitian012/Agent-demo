package com.aic4j.mapper;

import com.aic4j.entity.MemoryDeferredChange;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 待关联变更的数据访问。
 * 待核实记忆变更表，保存操作类型和待匹配目标；对应实体 MemoryDeferredChange、数据表 aic4j_memory_deferred。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryDeferredChangeMapper extends BaseMapper<MemoryDeferredChange> {}
