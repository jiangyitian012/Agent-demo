package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识文档版本表，保存分片策略、发布状态和索引状态。
 * 对应数据库表 aic4j_kb_version，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_version")
public class KnowledgeVersion {
    /** 知识文档版本主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的知识库 ID。 */
    public Long knowledgeId;
    /** 关联的知识文档 ID。 */
    public Long documentId;
    /** 知识文档版本号。 */
    public String versionNo;
    /** 分片策略：SMART=智能推荐，ENTRY=按条目，SECTION=按章节条款，QUESTION=按问答，TEXT=按段落，AUTO=原有自动，CUSTOM=自定义长度，GENERAL=原有通用，PARAGRAPH=原有段落，QA=原有问答；NULL=未设置。 */
    public String chunkStrategy;
    /** 文档版本的分片数量；NULL=未设置。 */
    public Integer chunkCount;
    /** 发布状态：DRAFT=草稿，PUBLISHED=已发布，OFFLINE=已下线；NULL=未设置。 */
    public String publishStatus;
    /** 向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置。 */
    public String vectorStatus;
    /** 发布或下线操作填写的原因；NULL=未设置。 */
    public String actionReason;
    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
    /** 最后更新时间；NULL=未设置。 */
    public LocalDateTime updatedAt;
}
