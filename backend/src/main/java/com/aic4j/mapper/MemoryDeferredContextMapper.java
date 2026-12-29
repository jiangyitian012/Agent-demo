package com.aic4j.mapper;

import com.aic4j.entity.MemoryDeferredContext;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 待关联事件的加密上下文数据访问。
 * 待核实记忆上下文表，加密保存用于后续确认的上下文；对应实体 MemoryDeferredContext、数据表 aic4j_memory_deferred_context。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryDeferredContextMapper extends BaseMapper<MemoryDeferredContext> {}
