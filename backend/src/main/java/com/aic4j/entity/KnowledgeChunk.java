package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识分片表，保存文档版本拆分后的文本及向量索引状态。
 * 对应数据库表 aic4j_kb_chunk，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_chunk")
public class KnowledgeChunk {
    /** 知识分片主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的知识库 ID。 */
    public Long knowledgeId;
    /** 关联的知识文档 ID。 */
    public Long documentId;
    /** 关联的知识文档版本 ID。 */
    public Long versionId;
    /** 分片在文档版本中的序号。 */
    public Integer chunkNo;
    /** 知识分片的文本内容。 */
    public String chunkText;
    /** 向量索引状态：ABSENT=未索引，PENDING=待索引，INDEXING=索引中，INDEXED=已索引，FAILED=失败，OFFLINE=已下线；NULL=未设置。 */
    public String vectorStatus;
    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
    /** 最后更新时间；NULL=未设置。 */
    public LocalDateTime updatedAt;
}
