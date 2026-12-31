package com.aic4j.service.impl.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Date1904Support;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.NumberToTextConverter;
import org.springframework.stereotype.Component;

/**
 * 读取 Excel 的工作表、原始行列和单元格值，向调用方逐行提供结果。
 *
 * <p>解析时保留原始列序号、文本格式、公式和缓存结果；未计算的公式及异常值均标记为不可靠，
 * 不能用于声称完整的精确统计。首个非空行作为候选表头；合并表头和数据超出表头会记录风险。
 * 本组件不负责权限、数据库写入、发布或模型调用。
 */
@Component
public class RagSpreadsheetParser {
    /** 单份工作簿最多读取的有效数据行数，避免异常文件无限占用资源。 */
    private static final int MAX_ROWS = 100_000;
    /** 单张工作表最多支持的原始列数。 */
    private static final int MAX_COLUMNS = 256;
    /** 单份工作簿最多读取的单元格数量。 */
    private static final int MAX_CELLS = 1_000_000;
    /** 单个单元格允许的字符上限，超过时明确报错，不静默截断。 */
    private static final int MAX_CELL_CHARS = 32_767;

    /**
     * 根据原始文件流解析工作簿，按照工作表和行的原始顺序通知接收方。
     *
     * @param input 已由调用方完成类型和大小检查的 Excel 输入流
     * @param visitor 接收表头、逐行内容和工作表结束通知的处理器
     * @throws IOException 工作簿无法读取或接收方处理失败时抛出
     */
    public void parse(InputStream input, Visitor visitor) throws IOException {
        if (input == null || visitor == null) {
            throw new IllegalArgumentException("Excel 文件和处理器不能为空");
        }
        // XLSX 的工作表常远大于压缩文件，使用事件读取，避免构造全部行列对象。
        java.io.BufferedInputStream buffered = new java.io.BufferedInputStream(input);
        buffered.mark(4);
        boolean zipped = buffered.read() == 'P' && buffered.read() == 'K';
        buffered.reset();
        if (zipped) {
            new RagXlsxReader().parse(buffered, visitor);
            return;
        }
        // 每个文件使用独立格式化器，直接读取公式缓存值，不执行公式或外部链接。
        DataFormatter formatter = new DataFormatter(Locale.ROOT);
        formatter.setUseCachedValuesForFormulaCells(true);
        try (Workbook workbook = WorkbookFactory.create(buffered)) {
            boolean date1904 = date1904(workbook);
            int totalRows = 0;
            int totalCells = 0;
            for (int sheetIndex = 0; sheetIndex < workbook.getNumberOfSheets(); sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                Row header = firstNonEmptyRow(sheet, formatter);
                if (header == null) {
                    visitor.emptySheet(sheetIndex, sheet.getSheetName());
                    continue;
                }
                int width = header.getLastCellNum();
                if (width < 1 || width > MAX_COLUMNS) {
                    throw new IllegalArgumentException("工作表列数超过允许范围");
                }
                List<Column> columns = columns(header, width, formatter);
                boolean complexHeader = hasMergedHeader(sheet, header.getRowNum());
                boolean hidden = workbook.isSheetHidden(sheetIndex) || workbook.isSheetVeryHidden(sheetIndex);
                visitor.beginSheet(sheetIndex, sheet.getSheetName(), header.getRowNum() + 1,
                        columns, complexHeader, hidden);

                int sheetRows = 0;
                for (int rowIndex = header.getRowNum() + 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                    Row row = sheet.getRow(rowIndex);
                    if (row == null || empty(row, formatter)) continue;
                    if (++totalRows > MAX_ROWS) throw new IllegalArgumentException("工作簿有效行数超过允许上限");
                    checkExtraColumns(row, width, formatter);
                    List<CellValue> values = new ArrayList<CellValue>(width);
                    for (int column = 0; column < width; column++) {
                        if (++totalCells > MAX_CELLS) throw new IllegalArgumentException("工作簿单元格数超过允许上限");
                        values.add(read(row.getCell(column, Row.MissingCellPolicy.RETURN_NULL_AND_BLANK),
                                column, formatter, date1904));
                    }
                    visitor.row(sheetIndex, rowIndex + 1, values, row.getZeroHeight());
                    sheetRows++;
                }
                visitor.endSheet(sheetIndex, sheetRows);
            }
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("Excel 文件无法解析，请检查格式、密码或文件内容", error);
        }
    }

    /**
     * 找到第一行包含可读取内容的行，空工作表返回 null。
     *
     * @param sheet 当前工作表
     * @param formatter 不执行公式的显示值格式化器
     * @return 首个非空行；工作表为空时返回 null
     */
    private Row firstNonEmptyRow(Sheet sheet, DataFormatter formatter) {
        for (int index = sheet.getFirstRowNum(); index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row != null && !empty(row, formatter)) return row;
        }
        return null;
    }

    /**
     * 判断行中是否存在值或公式；公式即使缓存为空，也必须保留供后续标记。
     *
     * @param row 待检查的行
     * @param formatter 显示值格式化器
     * @return 没有任何非空值或公式时返回 true
     */
    private boolean empty(Row row, DataFormatter formatter) {
        for (Cell cell : row) {
            if (cell.getCellType() == CellType.FORMULA) return false;
            if (!formatter.formatCellValue(cell).isBlank()) return false;
        }
        return true;
    }

    /**
     * 保留候选表头的所有原始列，包括空表头和重复表头。
     *
     * @param header 首个非空行
     * @param width 表头范围内的列数
     * @param formatter 显示值格式化器
     * @return 列号从 1 开始的表头列表
     */
    private List<Column> columns(Row header, int width, DataFormatter formatter) {
        List<Column> result = new ArrayList<Column>(width);
        for (int index = 0; index < width; index++) {
            Cell cell = header.getCell(index, Row.MissingCellPolicy.RETURN_NULL_AND_BLANK);
            String value = cell == null ? "" : formatter.formatCellValue(cell);
            if (value.length() > MAX_CELL_CHARS) throw new IllegalArgumentException("表头内容过长");
            boolean reliable = cell != null && cell.getCellType() != CellType.FORMULA && !value.isBlank();
            result.add(new Column(index + 1, value, reliable));
        }
        return result;
    }

    /**
     * 检测表头或数据区域是否包含合并单元格，避免把合并后的数据误认成完整行。
     *
     * @param sheet 当前工作表
     * @param headerRow 表头的零基行号
     * @return 表头或数据区域存在合并区域时返回 true
     */
    private boolean hasMergedHeader(Sheet sheet, int headerRow) {
        for (CellRangeAddress region : sheet.getMergedRegions()) {
            if (region.getLastRow() >= headerRow) return true;
        }
        return false;
    }

    /**
     * 检查表头范围之外是否存在数据，避免未定义的列被静默丢弃。
     *
     * @param row 待检查的数据行
     * @param width 表头确定的列数
     * @param formatter 显示值格式化器
     */
    private void checkExtraColumns(Row row, int width, DataFormatter formatter) {
        for (Cell cell : row) {
            if (cell.getColumnIndex() >= width
                    && (cell.getCellType() == CellType.FORMULA || !formatter.formatCellValue(cell).isBlank())) {
                throw new IllegalArgumentException("数据列超出表头范围，无法可靠确定字段");
            }
        }
    }

    /**
     * 将一个单元格转换为保留原值、显示值、公式和类型化值的结构。
     *
     * @param cell 原始单元格，null 表示该位置没有单元格
     * @param column 零基列号
     * @param formatter 不执行公式的显示值格式化器
     * @param date1904 当前工作簿是否使用 1904 日期系统
     * @return 可追溯的单元格值，列号从 1 开始
     */
    private CellValue read(Cell cell, int column, DataFormatter formatter, boolean date1904) {
        if (cell == null) return new CellValue(column + 1, "MISSING", "", "", null, null, "", true);
        CellType original = cell.getCellType();
        boolean formula = original == CellType.FORMULA;
        CellType effective = formula ? cell.getCachedFormulaResultType() : original;
        String formulaText = formula ? cell.getCellFormula() : "";
        String display = formatter.formatCellValue(cell);
        if (display.length() > MAX_CELL_CHARS) throw new IllegalArgumentException("单元格内容过长");
        if (effective == CellType.BLANK) return new CellValue(column + 1, "EMPTY", "", display, null, null, formulaText, !formula);
        if (effective == CellType.STRING) {
            String raw = cell.getStringCellValue();
            if (raw.length() > MAX_CELL_CHARS) throw new IllegalArgumentException("单元格内容过长");
            return new CellValue(column + 1, "TEXT", raw, display, null, null, formulaText, !formula);
        }
        if (effective == CellType.NUMERIC) {
            double number = cell.getNumericCellValue();
            String raw = NumberToTextConverter.toText(number);
            if (DateUtil.isCellDateFormatted(cell)) {
                LocalDateTime date = DateUtil.getLocalDateTime(number, date1904);
                return new CellValue(column + 1, "DATETIME", raw, display, null, date, formulaText, !formula);
            }
            BigDecimal decimal = new BigDecimal(raw);
            // 超过 Excel 的 15 位数值精度时无法恢复源头原文，因此明确标记不可靠。
            boolean precisionReliable = decimal.precision() <= 15 && decimal.abs().compareTo(new BigDecimal("1000000000000000")) < 0;
            return new CellValue(column + 1, "NUMBER", raw, display, decimal, null,
                    formulaText, !formula && precisionReliable);
        }
        if (effective == CellType.BOOLEAN) {
            return new CellValue(column + 1, "BOOLEAN", String.valueOf(cell.getBooleanCellValue()),
                    display, null, null, formulaText, !formula);
        }
        return new CellValue(column + 1, "ERROR", "", display, null, null, formulaText, false);
    }

    /**
     * 读取 Excel 的日期起点；XLS 和 XLSX 分别使用 POI 提供的工作簿信息。
     *
     * @param workbook 当前工作簿
     * @return 使用 1904 日期系统时为 true
     */
    private boolean date1904(Workbook workbook) {
        if (workbook instanceof Date1904Support) return ((Date1904Support) workbook).isDate1904();
        if (workbook instanceof HSSFWorkbook) return ((HSSFWorkbook) workbook).getWorkbook().isUsing1904DateWindowing();
        return false;
    }

    /** 表头列：保留原始列号、标题和标题是否适合直接用于精确查询。 */
    public record Column(int sourceColumn, String header, boolean reliable) {}

    /** 单元格：保留原始值、显示值、类型化结果、公式和可靠性。 */
    public record CellValue(int sourceColumn, String type, String raw, String display,
            BigDecimal number, LocalDateTime dateTime, String formula, boolean reliable) {}

    /**
     * 工作簿事件接收接口。实现者应在自己的事务和租户上下文中保存数据，
     * 不得依赖解析器线程默认的租户信息。
     */
    public interface Visitor {
        /**
         * 开始一个非空工作表。
         *
         * @param index 工作表零基序号
         * @param name 原始工作表名称
         * @param headerRow 表头的原始行号，从 1 开始
         * @param columns 表头列列表，包含空标题和重复标题
         * @param complexHeader 表头是否存在合并单元格
         * @param hidden 工作表是否隐藏
         */
        void beginSheet(int index, String name, int headerRow, List<Column> columns,
                boolean complexHeader, boolean hidden);

        /**
         * 接收一条原始数据行，空白行不会触发此方法。
         *
         * @param sheetIndex 工作表零基序号
         * @param sourceRow 原始行号，从 1 开始
         * @param values 按原始列号排序的单元格值
         * @param hidden 原始行是否隐藏
         */
        void row(int sheetIndex, int sourceRow, List<CellValue> values, boolean hidden);

        /**
         * 标记当前工作表读取结束。
         *
         * @param sheetIndex 工作表零基序号
         * @param rows 已读取的非空数据行数量
         */
        void endSheet(int sheetIndex, int rows);

        /**
         * 记录没有任何非空内容的工作表。
         *
         * @param sheetIndex 工作表零基序号
         * @param name 原始工作表名称
         */
        void emptySheet(int sheetIndex, String name);
    }
}
