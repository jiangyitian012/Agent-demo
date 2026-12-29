package com.aic4j.mapper;

import com.aic4j.entity.MemoryHistory;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库数据访问。
 * 记忆变更历史表，保存条目修改前的内容和状态；对应实体 MemoryHistory、数据表 aic4j_memory_history。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryHistoryMapper extends BaseMapper<MemoryHistory> {}
