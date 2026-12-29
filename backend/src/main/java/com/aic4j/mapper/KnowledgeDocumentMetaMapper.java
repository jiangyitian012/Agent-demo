package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeDocumentMeta;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库数据访问。
 * 知识文档元数据表，保存来源、状态和当前发布版本；对应实体 KnowledgeDocumentMeta、数据表 aic4j_kb_document。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeDocumentMetaMapper extends BaseMapper<KnowledgeDocumentMeta> {}
