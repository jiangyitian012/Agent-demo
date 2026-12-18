package com.aic4j.mapper;

import com.aic4j.entity.MemoryHistoryEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 事件历史日期的数据访问。 */
@Mapper
public interface MemoryHistoryEventMapper extends BaseMapper<MemoryHistoryEvent> {}
