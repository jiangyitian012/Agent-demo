package com.aic4j.mapper;

import com.aic4j.entity.ExternalSubject;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 第三方实体命名空间的数据访问。
 * 第三方实体隔离映射表；对应实体 ExternalSubject、数据表 aic4j_external_subject。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface ExternalSubjectMapper extends BaseMapper<ExternalSubject> {}
