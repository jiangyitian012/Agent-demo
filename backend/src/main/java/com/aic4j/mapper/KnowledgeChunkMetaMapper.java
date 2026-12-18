package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeChunkMeta;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 分片结构元数据的数据访问。 */
@Mapper
public interface KnowledgeChunkMetaMapper extends BaseMapper<KnowledgeChunkMeta> {}
