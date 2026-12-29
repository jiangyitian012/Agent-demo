package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 同一文档版本内可完整回取的条目及其来源页面。 */
@TableName("aic4j_kb_unit")
public class KnowledgeUnit {
    /** 完整知识条目主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 所属知识库 ID。 */
    public Long knowledgeId;
    /** 所属文档 ID。 */
    public Long documentId;
    /** 所属文档版本 ID；不同版本的条目相互独立。 */
    public Long versionId;
    /** 完整条目在该文档版本中的顺序，从 1 开始。 */
    public Integer unitNo;
    /** 完整条目的标题，例如菜品名称或合同条款标题。 */
    public String title;
    /** 完整条目正文，按原文顺序保存。 */
    public String content;
    /** 来源 PDF 物理页码数组的 JSON；空数组表示页码未知。 */
    public String pagesJson;
    /** 版本使用的原始文件资源 ID；NULL=未保存关联或旧文档。 */
    public Long sourceResourceId;
    /** 条目创建时间。 */
    public LocalDateTime createdAt;
}
