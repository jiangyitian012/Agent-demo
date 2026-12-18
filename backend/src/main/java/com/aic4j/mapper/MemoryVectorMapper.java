package com.aic4j.mapper;

import com.aic4j.entity.MemoryVector;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 记忆语义向量的数据访问。 */
@Mapper
public interface MemoryVectorMapper extends BaseMapper<MemoryVector> {}
