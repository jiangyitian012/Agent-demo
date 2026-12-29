package com.aic4j.mapper;

import com.aic4j.entity.MemoryEventMeta;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 事件日期的数据访问。
 * 事件记忆表，保存结构化日期、时区和来源信息；对应实体 MemoryEventMeta、数据表 aic4j_memory_event。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryEventMetaMapper extends BaseMapper<MemoryEventMeta> {}
