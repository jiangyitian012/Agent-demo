package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeChunk;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库数据访问。
 * 知识分片表，保存文档版本拆分后的文本及向量索引状态；对应实体 KnowledgeChunk、数据表 aic4j_kb_chunk。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeChunkMapper extends BaseMapper<KnowledgeChunk> {}
