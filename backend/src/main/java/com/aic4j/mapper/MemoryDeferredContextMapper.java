package com.aic4j.mapper;

import com.aic4j.entity.MemoryDeferredContext;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 待关联事件的加密上下文数据访问。 */
@Mapper
public interface MemoryDeferredContextMapper extends BaseMapper<MemoryDeferredContext> {}
