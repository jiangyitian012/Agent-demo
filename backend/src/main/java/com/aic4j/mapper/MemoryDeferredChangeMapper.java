package com.aic4j.mapper;

import com.aic4j.entity.MemoryDeferredChange;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 待关联变更的数据访问。 */
@Mapper
public interface MemoryDeferredChangeMapper extends BaseMapper<MemoryDeferredChange> {}
