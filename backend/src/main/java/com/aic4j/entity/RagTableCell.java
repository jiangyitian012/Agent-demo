package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 结构化表格单元格，保留原值和可追踪的行列位置。 */
@TableName("aic4j_rag_cell")
public class RagTableCell {
    /** 单元格主键，自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 所属租户标识。 */
    public Long tenantId;
    /** 所属表格标识。 */
    public Long tableId;
    /** 所属表格列标识。 */
    public Long columnId;
    /** 原始行号，从一开始。 */
    public Integer sourceRow;
    /** 原始列号，从一开始。 */
    public Integer sourceColumn;
    /** 值类型：MISSING=缺失，EMPTY=空值，TEXT=文本，NUMBER=数值，DATETIME=日期，BOOLEAN=布尔，ERROR=错误。 */
    public String valueType;
    /** 单元格原始内容；数值保存其可读取的十进制表达。 */
    public String rawValue;
    /** 按照工作簿格式生成的显示值。 */
    public String displayValue;
    /** 可靠数值的十进制文本；NULL=没有可用数值。 */
    public String numberValue;
    /** 可靠日期时间；NULL=没有可用日期。 */
    public LocalDateTime dateValue;
    /** 原始公式；空字符串表示单元格不是公式。 */
    public String formulaText;
    /** 值可靠性：true=可直接匹配，false=公式、错误或精度不确定。 */
    public Boolean reliable;
    /** 行可见性：true=隐藏，false=可见。 */
    public Boolean hiddenRow;
}
