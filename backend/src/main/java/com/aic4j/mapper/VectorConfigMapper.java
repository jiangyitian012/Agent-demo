package com.aic4j.mapper;

import com.aic4j.entity.VectorConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 检索能力配置的数据访问。
 * 向量数据库连接配置表，保存连接地址和加密后的访问凭据；对应实体 VectorConfig、数据表 aic4j_vector_config。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface VectorConfigMapper extends BaseMapper<VectorConfig> {}
