package com.aic4j.mapper;

import com.aic4j.entity.MemoryHistoryEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 事件历史日期的数据访问。
 * 事件历史详情表，保存事件修改前的起止日期；对应实体 MemoryHistoryEvent、数据表 aic4j_memory_history_event。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryHistoryEventMapper extends BaseMapper<MemoryHistoryEvent> {}
