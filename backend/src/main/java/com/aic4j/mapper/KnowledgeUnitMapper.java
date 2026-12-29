package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeUnit;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识条目的租户隔离数据访问。
 * 知识文档完整条目表，关联分片并支持按租户和版本回取完整上下文；对应实体 KnowledgeUnit、数据表 aic4j_kb_unit。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeUnitMapper extends BaseMapper<KnowledgeUnit> {}
