package com.aic4j.mapper;

import com.aic4j.entity.RagTableCell;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/** 表格单元格访问接口；批量写入避免逐单元格发起数据库请求。 */
public interface RagTableCellMapper extends BaseMapper<RagTableCell> {
    /**
     * 将同一租户的单元格批量写入数据库。行列和值均作为参数绑定，不拼接用户输入。
     *
     * @param items 当前批次的单元格列表，不能为空
     * @return 数据库确认写入的记录数
     */
    @Insert({
        "<script>",
        "INSERT INTO aic4j_rag_cell",
        "(tenant_id, table_id, column_id, source_row, source_column, value_type,",
        " raw_value, display_value, number_value, date_value, formula_text, reliable, hidden_row) VALUES",
        "<foreach collection='items' item='item' separator=','>",
        "(#{item.tenantId}, #{item.tableId}, #{item.columnId}, #{item.sourceRow},",
        " #{item.sourceColumn}, #{item.valueType}, #{item.rawValue}, #{item.displayValue},",
        " #{item.numberValue}, #{item.dateValue}, #{item.formulaText}, #{item.reliable}, #{item.hiddenRow})",
        "</foreach>",
        "</script>"
    })
    int insertBatch(@Param("items") List<RagTableCell> items);
}
