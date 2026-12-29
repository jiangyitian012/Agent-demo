package com.aic4j.mapper;

import com.aic4j.entity.Knowledge;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 使用 MyBatis-Plus 的基础数据访问接口。
 * 知识库基础信息表，保存知识库名称和描述；对应实体 Knowledge、数据表 ai_knowledge。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface KnowledgeMapper extends BaseMapper<Knowledge> {}
