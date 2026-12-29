package com.aic4j.mapper;

import com.aic4j.entity.MemoryVector;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆语义向量的数据访问。
 * 记忆向量表，保存向量模型标识、向量维度和向量内容；对应实体 MemoryVector、数据表 aic4j_memory_vector。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryVectorMapper extends BaseMapper<MemoryVector> {}
