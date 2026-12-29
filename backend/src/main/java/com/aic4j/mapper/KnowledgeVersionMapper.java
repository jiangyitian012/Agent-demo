package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库数据访问。
 * 知识文档版本表，保存分片策略、发布状态和索引状态；对应实体 KnowledgeVersion、数据表 aic4j_kb_version。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeVersionMapper extends BaseMapper<KnowledgeVersion> {}
