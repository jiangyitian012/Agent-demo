package com.aic4j.mapper;

import com.aic4j.entity.RetrievalModel;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 检索能力配置的数据访问。
 * 检索模型配置表，保存向量化与重排序模型连接配置；对应实体 RetrievalModel、数据表 aic4j_retrieval_model。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface RetrievalModelMapper extends BaseMapper<RetrievalModel> {}
