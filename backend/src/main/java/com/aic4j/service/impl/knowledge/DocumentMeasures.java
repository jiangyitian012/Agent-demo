package com.aic4j.service.impl.knowledge;

import com.aic4j.model.RagStructuredTable;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 为没有原生数值类型的 Word、CSV 和可靠 PDF 表格识别可统计列。
 * <p>
 * 先看表头是否明确表达可度量的含义，再检查整列非空值。
 * 一旦混有货币符号、范围、编码或多行内容，整列保留文本，避免只对部分行求和。
 * 工作簿有自己的单元格类型，不经过该规则。
 */
final class DocumentMeasures {
    /** 仅接受明确的度量表头，单位文字允许使用中英文括号。 */
    private static final Pattern MEASURE = Pattern.compile(
            "(?iu).*(?:金额|单价|价格|数量|重量|总价|小计|秒数|时长|费用|件数|销量|成本|"
                    + "\\b(?:amount|quantity|price|cost|weight|seconds|duration|total))"
                    + "(?:\\s*[(（](?:元|万元|件|秒|毫秒|分钟|小时|千克|kg|s|ms|usd|cny)[)）])?");
    /** 不允许自动剥离前导零、百分号、千分位或科学计数法。 */
    private static final Pattern DECIMAL = Pattern.compile("-?(?:0|[1-9][0-9]{0,14})(?:\\.[0-9]{1,12})?");
    private final Set<Integer> numeric = new HashSet<>();

    /**
     * @param table 已通过文档解析器结构检查的单表，列号沿用源文档编号
     */
    DocumentMeasures(RagStructuredTable table) {
        if (!table.reliable()) return;
        for (RagStructuredTable.Column column : table.columns()) {
            String header = column.header();
            if (column.reliable() && header != null && header.length() <= 128 && MEASURE.matcher(header.strip()).matches()) {
                numeric.add(column.sourceColumn());
            }
        }
        // 先做只读预检。批量写入开始后再发现混合类型，前面的行已不能安全回退为原文。
        for (RagStructuredTable.Row row : table.rows()) {
            if (numeric.isEmpty()) break;
            if (row == null || row.cells() == null) throw new IllegalArgumentException("文档表格数据行缺失");
            for (RagStructuredTable.Cell cell : row.cells()) {
                if (cell == null) throw new IllegalArgumentException("文档表格单元格缺失");
                String value = cell.value();
                if (!cell.reliable() || value == null || (!value.isEmpty() && !DECIMAL.matcher(value.strip()).matches())) {
                    numeric.remove(cell.sourceColumn());
                }
            }
        }
    }

    /**
     * @param cell 通过原始行列号校验的单元格
     * @param reliable 表格和该单元格都具备可追溯位置
     * @return 保留原文的值对象。只有已确认度量列额外携带十进制数，空单元格不补零
     */
    RagSpreadsheetParser.CellValue convert(RagStructuredTable.Cell cell, boolean reliable) {
        String raw = cell.value();
        String type = raw.isEmpty() ? "EMPTY" : "TEXT";
        BigDecimal number = null;
        if (reliable && !raw.isEmpty() && numeric.contains(cell.sourceColumn())) {
            number = new BigDecimal(raw.strip());
            type = "NUMBER";
        }
        return new RagSpreadsheetParser.CellValue(cell.sourceColumn(), type, raw, raw, number, null, "", reliable);
    }
}
