package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.RagWindow;
import com.aic4j.entity.RagTable;
import com.aic4j.entity.RagTableCell;
import com.aic4j.entity.RagTableColumn;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.mapper.RagTableCellMapper;
import com.aic4j.mapper.RagTableColumnMapper;
import com.aic4j.mapper.RagTableMapper;
import com.aic4j.model.KnowledgeTagFilter;
import com.aic4j.model.ModelCallContext;
import com.aic4j.model.RagStructuredTable;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RagTableService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 结构化表格服务：在草稿版本内保存 Excel 原始行列，并对已发布版本执行精确统计。
 *
 * <p>所有访问都使用当前可信租户上下文；查询先校验文档生效版本和字段可靠性，
 * 再通过 MyBatis-Plus 参数绑定完成全量计算。数据不完整时拒绝返回精确总数。
 */
@Service
public class RagTableServiceImpl implements RagTableService {
    /** 每次最多写入的单元格数，限制单条数据库请求的大小。 */
    private static final int BATCH_SIZE = 200;
    private final com.aic4j.mapper.KnowledgeSettingsMapper settings;
    private final RagSpreadsheetParser parser;
    private final RagTableMapper tables;
    private final RagTableColumnMapper columns;
    private final RagTableCellMapper cells;
    private final KnowledgeVersionMapper versions;
    private final KnowledgeDocumentMetaMapper documents;
    private final ObjectMapper json;

    /**
     * 注入 Excel 解析器、表格和知识版本的数据访问组件。
     *
     * @param settings 当前知识库启停状态，防止绕过停用限制
     * @param parser Excel 工作簿解析器
     * @param tables 结构化表格数据访问接口
     * @param columns 表头列数据访问接口
     * @param cells 单元格数据访问接口
     * @param versions 知识文档版本访问接口
     * @param documents 文档元数据访问接口
     * @param json 文档标签解析器
     */
    public RagTableServiceImpl(RagSpreadsheetParser parser, RagTableMapper tables,
            RagTableColumnMapper columns, RagTableCellMapper cells,
            KnowledgeVersionMapper versions, KnowledgeDocumentMetaMapper documents, ObjectMapper json,
            com.aic4j.mapper.KnowledgeSettingsMapper settings) {
        this.settings = settings;
        this.parser = parser;
        this.tables = tables;
        this.columns = columns;
        this.cells = cells;
        this.versions = versions;
        this.documents = documents;
        this.json = json;
    }

    /**
     * 将 Excel 解析到当前租户的草稿版本；失败时回滚该次导入写入的全部表格和单元格。
     *
     * @param versionId 目标草稿版本标识
     * @param input 待读取的 Excel 输入流
     * @return 成功读取的非空工作表数量
     */
    @Transactional(rollbackFor = Exception.class)
    public int importSpreadsheet(long versionId, InputStream input) {
        KnowledgeVersion version = requireVersion(versionId);
        if (!"DRAFT".equals(version.publishStatus)) throw new IllegalArgumentException("只能为草稿版本导入表格");
        if (tables.selectCount(new QueryWrapper<RagTable>().eq("version_id", versionId)) > 0)
            throw new IllegalStateException("该草稿版本已有表格，请使用新版本重试");
        ImportVisitor visitor = new ImportVisitor(version, TenantContext.require());
        try {
            parser.parse(input, visitor);
        } catch (java.io.IOException error) {
            throw new IllegalArgumentException("无法解析 Excel 文件", error);
        }
        if (visitor.sheetCount == 0) throw new IllegalArgumentException("工作簿中没有可导入的表格");
        return visitor.sheetCount;
    }

    /**
     * 把文档解析器产出的表格保存为可追踪的版本快照。
     *
     * <p>写入前检查行列位置，所有单元格通过已有的批量写入器入库；若解析器发现
     * 合并、缺列或图片等不确定结构，表格会保留但自动禁止精确统计。
     *
     * @param versionId 当前租户的草稿版本标识
     * @param parsedTables 文档中按来源顺序排列的结构化表格
     * @return 保存的表格数量
     */
    @Transactional(rollbackFor = Exception.class)
    public int importStructured(long versionId, List<RagStructuredTable> parsedTables) {
        KnowledgeVersion version = requireVersion(versionId);
        if (!"DRAFT".equals(version.publishStatus)) throw new IllegalArgumentException("只能为草稿版本导入表格");
        if (tables.selectCount(new QueryWrapper<RagTable>().eq("version_id", versionId)) > 0)
            throw new IllegalStateException("该草稿版本已有表格，请使用新版本重试");
        if (parsedTables == null || parsedTables.size() > 1000) throw new IllegalArgumentException("文档表格数量超出限制");
        ImportVisitor visitor = new ImportVisitor(version, TenantContext.require());
        java.util.Set<Integer> ordinals = new java.util.HashSet<Integer>();
        long totalCells = 0;
        for (RagStructuredTable table : parsedTables) {
            if (table == null || table.ordinal() < 0 || !ordinals.add(table.ordinal())
                    || table.name() == null || table.name().isBlank() || table.name().length() > 255
                    || table.headerRow() < 1 || table.columns() == null || table.columns().isEmpty()
                    || table.columns().size() > 256 || table.rows() == null || table.rows().size() > 100_000)
                throw new IllegalArgumentException("文档表格元信息无效或超出限制");
            totalCells += (long) table.columns().size() * table.rows().size();
            if (totalCells > 1_000_000) throw new IllegalArgumentException("文档表格单元格数量超出限制");
            List<RagSpreadsheetParser.Column> headers = new ArrayList<RagSpreadsheetParser.Column>();
            java.util.Set<Integer> positions = new java.util.HashSet<Integer>();
            for (RagStructuredTable.Column column : table.columns()) {
                if (column == null || column.sourceColumn() < 1 || !positions.add(column.sourceColumn())
                        || column.header() == null || column.header().length() > 1024)
                    throw new IllegalArgumentException("文档表格字段位置或标题无效");
                headers.add(new RagSpreadsheetParser.Column(column.sourceColumn(), column.header(),
                        column.reliable() && !column.header().isBlank()));
            }
            visitor.beginSheet(table.ordinal(), table.name(), table.headerRow(), headers, !table.reliable(), false);
            java.util.Set<Integer> rowsSeen = new java.util.HashSet<Integer>();
            for (RagStructuredTable.Row row : table.rows()) {
                if (row == null || row.sourceRow() <= table.headerRow() || !rowsSeen.add(row.sourceRow())
                        || row.cells() == null || row.cells().size() != headers.size())
                    throw new IllegalArgumentException("文档表格行位置或单元格数量无效");
                java.util.Set<Integer> cellsSeen = new java.util.HashSet<Integer>();
                List<RagSpreadsheetParser.CellValue> values = new ArrayList<RagSpreadsheetParser.CellValue>();
                for (RagStructuredTable.Cell cell : row.cells()) {
                    if (cell == null || !positions.contains(cell.sourceColumn()) || !cellsSeen.add(cell.sourceColumn())
                            || cell.value() == null || cell.value().length() > 32767)
                        throw new IllegalArgumentException("文档表格单元格位置或内容无效");
                    values.add(new RagSpreadsheetParser.CellValue(cell.sourceColumn(),
                            cell.value().isEmpty() ? "EMPTY" : "TEXT", cell.value(), cell.value(),
                            null, null, "", table.reliable() && cell.reliable()));
                }
                visitor.row(table.ordinal(), row.sourceRow(), values, false);
            }
            visitor.endSheet(table.ordinal(), table.rows().size());
        }
        return visitor.sheetCount;
    }

    /**
     * 返回当前租户指定版本的表格元信息与字段定义，不返回单元格敏感内容。
     *
     * @param versionId 当前租户内的知识版本标识
     * @return 包含表格来源、字段、行数和可靠性的列表
     */
    public List<Map<String, Object>> listTables(long versionId) {
        requireVersion(versionId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (RagTable table : tables.selectList(new QueryWrapper<RagTable>()
                .eq("version_id", versionId).orderByAsc("sheet_index"))) {
            List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
            for (RagTableColumn column : columns.selectList(new QueryWrapper<RagTableColumn>()
                    .eq("table_id", table.id).orderByAsc("source_column"))) {
                Map<String, Object> field = new LinkedHashMap<String, Object>();
                field.put("columnId", column.id);
                field.put("sourceColumn", column.sourceColumn);
                field.put("header", column.headerText);
                field.put("reliable", column.reliable);
                fields.add(field);
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("tableId", table.id);
            item.put("versionId", table.versionId);
            item.put("sheetName", table.sheetName);
            item.put("headerRow", table.headerRow);
            item.put("rowCount", table.rowCount);
            item.put("complete", table.complete);
            item.put("complexHeader", table.complexHeader);
            item.put("columns", fields);
            result.add(item);
        }
        return result;
    }

    /**
     * 对当前已发布版本执行单字段精确等值统计，不使用向量召回结果推算总数。
     *
     * @param tableId 目标表格标识
     * @param columnId 目标字段标识
     * @param value 按原值进行二进制比较的文本
     * @return 统计结果与文档版本、工作表、字段和完整性
     */
    @Transactional(readOnly = true)
    public Map<String, Object> countExact(long tableId, long columnId, String value) {
        if (value == null || value.isEmpty() || value.length() > 32767) throw new IllegalArgumentException("查询值不能为空或超过长度限制");
        ColumnScope scope = requireCompleteColumn(tableId, columnId);
        RagTable table = scope.table();
        RagTableColumn column = scope.column();
        long count = cells.selectCount(new QueryWrapper<RagTableCell>()
                .eq("table_id", table.id).eq("column_id", column.id)
                .eq("raw_value", value));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("operation", "COUNT_ROWS");
        result.put("comparison", "RAW_EQUAL");
        result.put("count", count);
        result.put("tableId", table.id);
        result.put("versionId", scope.version().id);
        result.put("sheetName", table.sheetName);
        result.put("columnId", column.id);
        result.put("header", column.headerText);
        result.put("scannedRows", scope.observed());
        result.put("complete", true);
        return result;
    }

    /**
     * 检查当前租户对已发布表格字段的访问范围、数据完整性和可靠性。
     *
     * @param tableId 要查询的表格标识
     * @param columnId 所属表格的字段标识
     * @return 已验证的表格、版本、字段和已读取行数
     */
    private ColumnScope requireCompleteColumn(long tableId, long columnId) {
        RagTable table = tables.selectById(tableId);
        if (table == null) throw new IllegalArgumentException("表格不存在");
        KnowledgeVersion version = requireVersion(table.versionId);
        // 结构化查询不依赖向量召回，因此这里独立检查知识库启停状态。
        var configuration = settings.selectById(table.knowledgeId);
        if (configuration == null || !"ACTIVE".equals(configuration.status))
            throw new IllegalArgumentException("知识库已停用或配置不可用");
        KnowledgeDocumentMeta document = documents.selectById(table.documentId);
        if (!table.knowledgeId.equals(version.knowledgeId) || !table.documentId.equals(version.documentId)
                || !"PUBLISHED".equals(version.publishStatus) || document == null
                || !Long.valueOf(version.id).equals(document.currentVersionId))
            throw new IllegalArgumentException("只能查询当前已发布的文档版本");
        // 第三方调用可能限定文档标签；统计与普通知识召回必须采用同一过滤边界。
        List<List<String>> groups = ModelCallContext.knowledgeTagGroups(table.knowledgeId);
        if (groups != null && !groups.isEmpty()) {
            try {
                List<String> tags = document.tagsJson == null || document.tagsJson.isBlank()
                        ? List.of() : KnowledgeTagFilter.tags(json.readTree(document.tagsJson));
                if (!KnowledgeTagFilter.matches(tags, groups)) throw new IllegalArgumentException("表格不存在");
            } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
                throw new IllegalStateException("文档标签格式异常，已停止表格查询", error);
            }
        }
        RagTableColumn column = columns.selectById(columnId);
        if (column == null || !table.id.equals(column.tableId)) throw new IllegalArgumentException("表格字段不存在");
        if (!Boolean.TRUE.equals(table.complete) || Boolean.TRUE.equals(table.complexHeader)
                || !Boolean.TRUE.equals(column.reliable)) {
            throw new IllegalStateException("表格字段存在不确定或不完整内容，无法给出精确统计");
        }
        // 每个原始行在该字段下只有一个单元格；匹配数量因此等于满足条件的原始行数。
        long observed = cells.selectCount(new QueryWrapper<RagTableCell>()
                .eq("table_id", table.id).eq("column_id", column.id));
        if (table.rowCount == null || observed != table.rowCount.longValue()
                || cells.selectCount(new QueryWrapper<RagTableCell>().eq("table_id", table.id)
                        .eq("column_id", column.id).eq("reliable", false)) > 0)
            throw new IllegalStateException("表格字段的记录数量不完整，无法给出精确统计");
        return new ColumnScope(table, version, column, observed);
    }

    /** 已校验授权和完整性的表格字段范围。 */
    private record ColumnScope(RagTable table, KnowledgeVersion version, RagTableColumn column, long observed) {}

    /**
     * 对可靠数值字段逐项执行十进制全表计算，不使用浮点运算或召回候选。
     *
     * <p>空值和缺失值不参加数值计算，并单独报告数量；文本、日期、公式或不可靠
     * 值会导致整次查询失败。平均值无法整除时保留 12 位小数，并明确返回舍入方式。
     *
     * @param tableId 已发布表格标识
     * @param columnId 需要统计的字段标识
     * @param operation 支持 SUM、MIN、MAX、AVG，均为固定白名单
     * @return 十进制字符串结果和完整的统计范围
     */
    @Transactional(readOnly = true)
    public Map<String, Object> aggregateNumeric(long tableId, long columnId, String operation) {
        if (operation == null || !List.of("SUM", "MIN", "MAX", "AVG").contains(operation))
            throw new IllegalArgumentException("不支持的数值统计操作");
        ColumnScope scope = requireCompleteColumn(tableId, columnId);
        if (scope.observed() > 100_000) throw new IllegalArgumentException("表格行数超过当前数值统计上限");
        List<RagTableCell> values = cells.selectList(new QueryWrapper<RagTableCell>()
                .select("value_type", "number_value", "reliable").eq("table_id", tableId)
                .eq("column_id", columnId).orderByAsc("source_row"));
        if (values.size() != scope.observed()) throw new IllegalStateException("数值字段的记录不完整");
        java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
        java.math.BigDecimal min = null;
        java.math.BigDecimal max = null;
        long numericRows = 0;
        long emptyRows = 0;
        for (RagTableCell cell : values) {
            if (!Boolean.TRUE.equals(cell.reliable)) throw new IllegalStateException("字段包含不可靠的数值");
            if ("EMPTY".equals(cell.valueType) || "MISSING".equals(cell.valueType)) {
                emptyRows++;
                continue;
            }
            if (!"NUMBER".equals(cell.valueType) || cell.numberValue == null || cell.numberValue.length() > 128)
                throw new IllegalStateException("字段包含非数值或不可确认的内容，无法执行数值统计");
            java.math.BigDecimal number;
            try {
                number = new java.math.BigDecimal(cell.numberValue);
            } catch (NumberFormatException error) {
                throw new IllegalStateException("字段包含无效的数值", error);
            }
            if (number.precision() > 30 || Math.abs((long) number.scale()) > 30)
                throw new IllegalStateException("字段数值精度超出当前统计范围");
            sum = sum.add(number);
            if (min == null || number.compareTo(min) < 0) min = number;
            if (max == null || number.compareTo(max) > 0) max = number;
            numericRows++;
        }
        if (numericRows == 0) throw new IllegalStateException("字段没有可用于统计的数值");
        java.math.BigDecimal value;
        boolean exact = true;
        if ("SUM".equals(operation)) value = sum;
        else if ("MIN".equals(operation)) value = min;
        else if ("MAX".equals(operation)) value = max;
        else {
            try {
                value = sum.divide(java.math.BigDecimal.valueOf(numericRows));
            } catch (ArithmeticException nonTerminating) {
                value = sum.divide(java.math.BigDecimal.valueOf(numericRows), 12, java.math.RoundingMode.HALF_UP);
                exact = false;
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("operation", operation);
        result.put("value", value.toPlainString());
        result.put("exact", exact);
        result.put("rounding", exact ? "NONE" : "HALF_UP_12_DECIMALS");
        result.put("sum", sum.toPlainString());
        result.put("numericRows", numericRows);
        result.put("emptyRows", emptyRows);
        result.put("scannedRows", scope.observed());
        result.put("tableId", tableId);
        result.put("versionId", scope.version().id);
        result.put("sheetName", scope.table().sheetName);
        result.put("columnId", columnId);
        result.put("header", scope.column().headerText);
        result.put("complete", true);
        return result;
    }

    /**
     * 对授权的已发布快照执行单字段等值筛选，并按原始行号分页返回整行。
     *
     * <p>先复用全表统计的租户、标签、版本及字段可靠性检查，再用固定字段和
     * 参数化原值读取目标行。分页参数均经过数值范围校验，不接受调用方提供 SQL。
     * 单页原文总量超过限制时明确拒绝，避免返回不完整结果。
     *
     * @param tableId 已发布表格标识
     * @param columnId 筛选字段标识
     * @param value 要匹配的原始文本
     * @param page 页号，从一开始
     * @param pageSize 每页行数，最大 50
     * @return 来源、完整匹配总数、字段定义及当前页的原始行列
     */
    @Transactional(readOnly = true)
    public Map<String, Object> rowsExact(long tableId, long columnId, String value, int page, int pageSize) {
        if (page < 1 || page > 10_000 || pageSize < 1 || pageSize > 50)
            throw new IllegalArgumentException("页号或每页行数超出允许范围");
        Map<String, Object> summary = countExact(tableId, columnId, value);
        int offset = (page - 1) * pageSize;
        List<RagTableCell> matches = cells.selectList(new QueryWrapper<RagTableCell>()
                .select("source_row").eq("table_id", tableId).eq("column_id", columnId)
                .eq("raw_value", value).orderByAsc("source_row")
                .last("LIMIT " + pageSize + " OFFSET " + offset));
        List<Integer> positions = new ArrayList<Integer>();
        for (RagTableCell match : matches) positions.add(match.sourceRow);
        return details(tableId, positions, page, pageSize, summary, null);
    }

    /**
     * 在同一数据库快照中分批读取条件列。原始行号为游标，末行不足一批也逐行校验。
     * <p>查询先校验每个字段的归属及完整性，批次只读取所需列。超时或缺列时抛错，不返回部分结果。
     *
     * @param tableId 目标表格
     * @param body 白名单内的筛选、分组与统计请求
     * @return 版本、工作表、筛选条件和统计证据
     */
    @Transactional(readOnly = true, timeout = 30, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> query(long tableId, com.fasterxml.jackson.databind.JsonNode body) {
        return analyze(tableId, body, null);
    }

    /**
     * 第三方结构化查询单独检查明细、统计、分组权限，任何未明确授予的操作都拒绝。
     *
     * @param window 由授权服务读取的规则，禁止绑定客户端请求
     * @param body 白名单操作及筛选条件
     * @return 仅覆盖授权数据的统计或明细
     */
    @Transactional(readOnly = true, timeout = 30)
    public Map<String, Object> restricted(RagWindow window, com.fasterxml.jackson.databind.JsonNode body) {
        if (window == null || !Long.valueOf(TenantContext.require()).equals(window.tenantId)
                || !Boolean.TRUE.equals("ROWS".equals(body.path("operation").asText()) ? window.allowRows : window.allowStats)
                || (body.has("groupBy") && !Boolean.TRUE.equals(window.allowGroup)))
            throw new com.aic4j.service.ConsoleAccessDeniedException("当前凭据未获此项表格权限");
        return analyze(window.tableId, body, window);
    }

    /** 先限制查询字段与原始行区间，再做逐行过滤、计算、分组、分页。 */
    private Map<String, Object> analyze(long tableId, com.fasterxml.jackson.databind.JsonNode body, RagWindow window) {
        RagTableAnalysis analysis = new RagTableAnalysis(body);
        java.util.Set<Long> fields = analysis.fields();
        if (window != null && !window.columns().containsAll(fields))
            throw new com.aic4j.service.ConsoleAccessDeniedException("查询包含未授权的目标、筛选或分组字段");
        ColumnScope target = requireCompleteColumn(tableId, body.path("columnId").longValue());
        for (Long field : fields) {
            if (!target.column().id.equals(field)) requireCompleteColumn(tableId, field);
        }
        if (window != null && !target.version().id.equals(window.versionId))
            throw new com.aic4j.service.ConsoleAccessDeniedException("版本不在授权范围内");
        if (target.observed() > 100000) throw new IllegalArgumentException("扫描超过十万行");
        int cursor = analysis.descending() ? Integer.MAX_VALUE : 0;
        int batch = 256 * fields.size();
        long start = System.nanoTime();
        while (true) {
            if (System.nanoTime() - start > 30_000_000_000L) throw new IllegalStateException("查询超时，未返回部分结果");
            QueryWrapper<RagTableCell> filter = new QueryWrapper<RagTableCell>()
                    .select("column_id", "source_row", "raw_value", "number_value", "date_value", "value_type", "reliable")
                    .eq("table_id", tableId).in("column_id", fields);
            if (window != null) filter.between("source_row", window.firstRow, window.lastRow);
            if (analysis.descending()) filter.lt("source_row", cursor).orderByDesc("source_row");
            else filter.gt("source_row", cursor).orderByAsc("source_row");
            List<RagTableCell> slice = cells.selectList(filter.orderByAsc("source_column").last("LIMIT " + batch));
            if (slice.isEmpty()) break;
            Map<Long, RagTableCell> row = new HashMap<Long, RagTableCell>();
            for (RagTableCell cell : slice) {
                if (!row.isEmpty() && cursor != cell.sourceRow) {
                    analysis.accept(cursor, row);
                    row.clear();
                }
                cursor = cell.sourceRow;
                if (row.put(cell.columnId, cell) != null) throw new IllegalStateException("存在重复单元格");
            }
            analysis.accept(cursor, row);
            if (slice.size() < batch) break;
        }
        Map<String, Object> result = analysis.finish(window == null ? target.observed() : window.rowCount);
        result.put("sheetName", target.table().sheetName);
        result.put("versionId", target.version().id);
        result.put("documentId", target.table().documentId);
        result.put("tableId", tableId);
        result.put("header", target.column().headerText);
        result.put("filters", body.has("filters") ? body.get("filters") : List.of());
        result.put("groupBy", body.get("groupBy"));
        result.put("order", analysis.descending() ? "DESC" : "ASC");
        if (!"ROWS".equals(result.get("operation"))) return result;
        return details(tableId, analysis.positions(), (Integer) result.get("page"), (Integer) result.get("pageSize"), result, window);
    }

    /**
     * 二次读取命中的一页原始行，在回传前确认每行的列数和列归属。
     *
     * @param tableId 已校验的表格
     * @param positions 本页原始行号，顺序由查询决定
     * @param page 页码
     * @param pageSize 每页行数
     * @param summary 完整范围的匹配摘要
     * @return 含原值、显示值和页码的查询结果
     */
    private Map<String, Object> details(long tableId, List<Integer> positions, int page, int pageSize,
            Map<String, Object> summary, RagWindow window) {
        // 明细二次回表也要重新限定列白名单，避免通过结果值或字段元数据获得未授权列。
        java.util.Set<Long> projection = window == null ? java.util.Set.of() : window.columns();
        Map<Integer, List<Map<String, Object>>> grouped = new LinkedHashMap<Integer, List<Map<String, Object>>>();
        for (Integer position : positions) grouped.put(position, new ArrayList<Map<String, Object>>());
        int contentLength = 0;
        if (!positions.isEmpty()) {
            for (RagTableCell cell : cells.selectList(new QueryWrapper<RagTableCell>()
                    .eq("table_id", tableId).in("source_row", positions)
                    .in(window != null, "column_id", projection)
                    .orderByAsc("source_row").orderByAsc("source_column"))) {
                List<Map<String, Object>> row = grouped.get(cell.sourceRow);
                if (row == null) throw new IllegalStateException("表格行位置不一致");
                contentLength += (cell.rawValue == null ? 0 : cell.rawValue.length());
                contentLength += (cell.displayValue == null ? 0 : cell.displayValue.length());
                if (contentLength > 500_000) throw new IllegalArgumentException("当前页内容过多，请缩小每页行数");
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("columnId", cell.columnId);
                item.put("sourceColumn", cell.sourceColumn);
                item.put("type", cell.valueType);
                item.put("rawValue", cell.rawValue);
                item.put("displayValue", cell.displayValue);
                item.put("reliable", cell.reliable);
                row.add(item);
            }
        }
        List<Map<String, Object>> resultRows = new ArrayList<Map<String, Object>>();
        for (Map.Entry<Integer, List<Map<String, Object>>> entry : grouped.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("sourceRow", entry.getKey());
            row.put("cells", entry.getValue());
            resultRows.add(row);
        }
        List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
        java.util.Set<Long> fieldIds = new java.util.HashSet<Long>();
        for (RagTableColumn field : columns.selectList(new QueryWrapper<RagTableColumn>()
                .eq("table_id", tableId).in(window != null, "id", projection).orderByAsc("source_column"))) {
            fieldIds.add(field.id);
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("columnId", field.id);
            item.put("sourceColumn", field.sourceColumn);
            item.put("header", field.headerText);
            item.put("reliable", field.reliable);
            fields.add(item);
        }
        if (window != null && !projection.equals(fieldIds)) throw new com.aic4j.service.ConsoleAccessDeniedException("授权字段已失效");
        for (List<Map<String, Object>> row : grouped.values()) {
            if (row.size() != fields.size()) throw new IllegalStateException("表格行不完整，无法返回精确结果");
            java.util.Set<Long> seen = new java.util.HashSet<Long>();
            for (Map<String, Object> item : row) {
                Long fieldId = (Long) item.get("columnId");
                if (!fieldIds.contains(fieldId) || !seen.add(fieldId))
                    throw new IllegalStateException("表格行列关系异常，无法返回精确结果");
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>(summary);
        result.put("page", page);
        result.put("pageSize", pageSize);
        result.put("columns", fields);
        result.put("rows", resultRows);
        return result;
    }

    /**
     * 查找当前租户的知识版本，不允许跨租户或不存在的版本进入后续操作。
     *
     * @param versionId 待查询版本标识
     * @return 当前租户可访问的知识版本
     */
    private KnowledgeVersion requireVersion(long versionId) {
        KnowledgeVersion version = versions.selectById(versionId);
        if (version == null) throw new IllegalArgumentException("知识版本不存在");
        return version;
    }

    /**
     * Excel 逐行写入处理器，按固定数量缓存单元格并批量入库。
     * 同一工作表和同一事务内保存表头、数据及完成标记。
     */
    private final class ImportVisitor implements RagSpreadsheetParser.Visitor {
        private final KnowledgeVersion version;
        private final long tenantId;
        private final List<RagTableCell> pending = new ArrayList<RagTableCell>();
        private final Map<Integer, RagTableColumn> currentColumns = new LinkedHashMap<Integer, RagTableColumn>();
        private RagTable currentTable;
        private int sheetCount;

        /**
         * 创建与草稿版本和可信租户绑定的导入处理器。
         *
         * @param version 当前草稿版本
         * @param tenantId 已认证的租户标识
         */
        private ImportVisitor(KnowledgeVersion version, long tenantId) {
            this.version = version;
            this.tenantId = tenantId;
        }

        /**
         * 创建表格和表头字段；空表头、重复表头及合并表头标记为不可安全统计。
         *
         * @param index 工作表零基序号
         * @param name 原始工作表名称
         * @param headerRow 表头原始行号
         * @param headers 原始字段列表
         * @param complexHeader 表头是否存在合并区域
         * @param hidden 工作表是否隐藏
         */
        public void beginSheet(int index, String name, int headerRow,
                List<RagSpreadsheetParser.Column> headers, boolean complexHeader, boolean hidden) {
            currentTable = new RagTable();
            currentTable.tenantId = tenantId;
            currentTable.knowledgeId = version.knowledgeId;
            currentTable.documentId = version.documentId;
            currentTable.versionId = version.id;
            currentTable.sheetName = name;
            currentTable.sheetIndex = index;
            currentTable.headerRow = headerRow;
            currentTable.rowCount = 0;
            currentTable.columnCount = headers.size();
            currentTable.complete = false;
            currentTable.complexHeader = complexHeader;
            currentTable.hiddenSheet = hidden;
            currentTable.createdAt = LocalDateTime.now();
            tables.insert(currentTable);
            currentColumns.clear();
            Map<String, Integer> headerCounts = new HashMap<String, Integer>();
            for (RagSpreadsheetParser.Column header : headers) {
                String nameValue = header.header();
                headerCounts.put(nameValue, headerCounts.getOrDefault(nameValue, 0) + 1);
            }
            for (RagSpreadsheetParser.Column header : headers) {
                if (header.header().length() > 1024) throw new IllegalArgumentException("表头内容过长");
                RagTableColumn field = new RagTableColumn();
                field.tenantId = tenantId;
                field.tableId = currentTable.id;
                field.sourceColumn = header.sourceColumn();
                field.headerText = header.header();
                field.reliable = header.reliable() && !complexHeader && headerCounts.get(header.header()) == 1;
                columns.insert(field);
                currentColumns.put(field.sourceColumn, field);
            }
        }

        /**
         * 将原始数据行转换为带来源的单元格记录，并按固定批次写入。
         *
         * @param sheetIndex 工作表零基序号
         * @param sourceRow 原始行号
         * @param values 本行各列的原始值和可靠性
         * @param hidden 当前行是否隐藏
         */
        public void row(int sheetIndex, int sourceRow,
                List<RagSpreadsheetParser.CellValue> values, boolean hidden) {
            for (RagSpreadsheetParser.CellValue value : values) {
                RagTableColumn field = currentColumns.get(value.sourceColumn());
                if (field == null) throw new IllegalStateException("单元格找不到对应表头");
                RagTableCell cell = new RagTableCell();
                cell.tenantId = tenantId;
                cell.tableId = currentTable.id;
                cell.columnId = field.id;
                cell.sourceRow = sourceRow;
                cell.sourceColumn = value.sourceColumn();
                cell.valueType = value.type();
                cell.rawValue = value.raw();
                cell.displayValue = value.display();
                cell.numberValue = value.number() == null ? null : value.number().toPlainString();
                cell.dateValue = value.dateTime();
                cell.formulaText = value.formula();
                cell.reliable = value.reliable();
                cell.hiddenRow = hidden;
                if (cell.numberValue != null && cell.numberValue.length() > 128) {
                    cell.numberValue = null;
                    cell.reliable = false;
                }
                if (!Boolean.TRUE.equals(cell.reliable)) field.reliable = false;
                pending.add(cell);
                if (pending.size() >= BATCH_SIZE) flush();
            }
        }

        /**
         * 写入剩余单元格、字段可靠性和工作表完成状态。
         *
         * @param sheetIndex 工作表零基序号
         * @param rows 已处理的非空数据行数量
         */
        public void endSheet(int sheetIndex, int rows) {
            flush();
            for (RagTableColumn field : currentColumns.values()) columns.updateById(field);
            currentTable.rowCount = rows;
            currentTable.complete = true;
            tables.updateById(currentTable);
            sheetCount++;
        }

        /**
         * 空工作表不创建可查询表格。
         *
         * @param sheetIndex 工作表零基序号
         * @param name 原始工作表名称
         */
        public void emptySheet(int sheetIndex, String name) {
            // 没有数据时只结束当前工作表，不能生成看似可用的空表格。
        }

        /** 使用参数化批量写入，全部写入成功后清空当前缓冲。 */
        private void flush() {
            if (pending.isEmpty()) return;
            int expected = pending.size();
            int written = cells.insertBatch(pending);
            if (written != expected) throw new IllegalStateException("表格单元格批量写入不完整");
            pending.clear();
        }
    }
}
