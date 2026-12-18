package com.aic4j.mapper;

import com.aic4j.entity.AccessKey;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 第三方调用凭据数据访问。 */
@Mapper
public interface AccessKeyMapper extends BaseMapper<AccessKey> {}
