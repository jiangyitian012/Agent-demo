package com.aic4j.mapper;

import com.aic4j.entity.Document;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 使用 MyBatis-Plus 的基础数据访问接口。
 * 知识文档表，保存文档正文及所属知识库；对应实体 Document、数据表 ai_document。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface DocumentMapper extends BaseMapper<Document> {}
