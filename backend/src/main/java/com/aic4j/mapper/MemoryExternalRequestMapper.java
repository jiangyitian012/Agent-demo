package com.aic4j.mapper;

import com.aic4j.entity.MemoryExternalRequest;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 第三方记忆请求幂等记录的数据访问。 */
@Mapper
public interface MemoryExternalRequestMapper extends BaseMapper<MemoryExternalRequest> {}
