package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识库检索设置表，保存切片策略、向量模型和重排序模型。
 * 对应数据库表 aic4j_kb_settings，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_settings")
public class KnowledgeSettings {
    /** 关联的知识库 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 知识库业务编码；NULL=未设置。 */
    public String knowledgeCode;
    /** 使用范围：AGENT=智能体，GLOBAL=全局，PRIVATE=私有；NULL=未设置。 */
    public String businessScope;
    /** 分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置。 */
    public String chunkStrategy;
    /** 知识库状态：ACTIVE=启用，INACTIVE=停用，DELETED=已删除；NULL=未设置。 */
    public String status;
    /** 备注说明；NULL=未设置。 */
    public String remark;

    /** 向量数据库连接配置 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long vectorInstanceId;

    /** 向量化（Embedding）模型配置 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long embeddingModelId;

    /** 重排序（Rerank）模型配置 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long rerankModelId;

    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
    /** 最后更新时间；NULL=未设置。 */
    public LocalDateTime updatedAt;
}
