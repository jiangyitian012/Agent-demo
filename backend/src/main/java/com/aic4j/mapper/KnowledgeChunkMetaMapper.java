package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeChunkMeta;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分片结构元数据的数据访问。
 * 知识分片元数据表，保存分片对应的结构化来源信息；对应实体 KnowledgeChunkMeta、数据表 aic4j_kb_chunk_meta。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeChunkMetaMapper extends BaseMapper<KnowledgeChunkMeta> {}
