package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 结构化表格列，保留原始表头和列位置。 */
@TableName("aic4j_rag_column")
public class RagTableColumn {
    /** 表格列主键，自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 所属租户标识。 */
    public Long tenantId;
    /** 所属结构化表格标识。 */
    public Long tableId;
    /** 原始列号，从一开始。 */
    public Integer sourceColumn;
    /** 原始表头文本，不自动推断业务含义。 */
    public String headerText;
    /** 查询状态：true=字段和数据可用于精确匹配，false=存在不确定内容。 */
    public Boolean reliable;
}
