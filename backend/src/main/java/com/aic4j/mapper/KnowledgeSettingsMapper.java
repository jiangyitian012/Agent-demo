package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeSettings;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库数据访问。
 * 知识库检索设置表，保存切片策略、向量模型和重排序模型；对应实体 KnowledgeSettings、数据表 aic4j_kb_settings。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeSettingsMapper extends BaseMapper<KnowledgeSettings> {}
