package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 结构化分片的章节、类型和原文块范围。 */
@TableName("aic4j_kb_chunk_meta")
public class KnowledgeChunkMeta {
    /** 关联的知识分片 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 分片来源、章节等元数据的 JSON 内容。 */
    public String metadataJson;
}
