package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 文档版本内的结构化表格，记录工作表来源、数据范围及可靠性。 */
@TableName("aic4j_rag_table")
public class RagTable {
    /** 表格主键，自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 所属租户标识，由可信租户上下文写入。 */
    public Long tenantId;
    /** 所属知识库标识。 */
    public Long knowledgeId;
    /** 所属文档标识。 */
    public Long documentId;
    /** 所属文档版本标识。 */
    public Long versionId;
    /** 原始工作表名称或文档内表格的来源名称。 */
    public String sheetName;
    /** 工作表原始顺序，从零开始。 */
    public Integer sheetIndex;
    /** 候选表头的原始行号，从一开始。 */
    public Integer headerRow;
    /** 读取到的数据行数；Excel 跳过完全为空的行。 */
    public Integer rowCount;
    /** 候选表头范围内的列数。 */
    public Integer columnCount;
    /** 解析状态：true=完整读取，false=尚未完成。 */
    public Boolean complete;
    /** 结构可靠性：true=包含合并、图片等不确定结构，false=未检测到这类结构。 */
    public Boolean complexHeader;
    /** 工作表可见性：true=隐藏，false=可见。 */
    public Boolean hiddenSheet;
    /** 结构化表格的创建时间。 */
    public LocalDateTime createdAt;
}
