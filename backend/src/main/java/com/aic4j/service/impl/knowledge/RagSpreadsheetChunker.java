package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 将 Excel 数据行转换为保留工作表名、行号和表头的知识检索分片。
 *
 * <p>结构化行列另由表格服务保存；本组件只负责生成可用于语义召回的文本，
 * 不能用这些分片推算整个表格的统计结果。
 */
@Component
public class RagSpreadsheetChunker {
    private static final int MAX_PART = 500;
    private static final int MAX_ROW = 100_000;
    private final RagSpreadsheetParser parser;
    private final RagImportProgress progress;

    /**
     * 注入工作簿解析器。
     *
     * @param progress 解析任务的进度与租约
     * @param parser Excel 结构解析器
     */
    public RagSpreadsheetChunker(RagSpreadsheetParser parser, RagImportProgress progress) {
        this.progress = progress;
        this.parser = parser;
    }

    /**
     * 按表头和原始行号生成分片与完整行条目。
     *
     * @param input 已通过文件大小校验的 Excel 输入流
     * @return 每一行对应的检索分片列表
     * @throws IOException 工作簿读取失败时抛出
     */
    public List<KnowledgeChunkDraft> split(InputStream input) throws IOException {
        RowVisitor visitor = new RowVisitor();
        parser.parse(input, visitor);
        if (visitor.parts.isEmpty()) throw new IllegalArgumentException("工作簿没有可检索的数据行");
        return visitor.parts;
    }

    /** 按原始行生成完整条目，并把过长的条目拆成保留来源前缀的子片。 */
    private final class RowVisitor implements RagSpreadsheetParser.Visitor {
        private final List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
        private List<RagSpreadsheetParser.Column> columns = List.of();
        private String sheetName = "";
        private boolean complex;
        // 一个共享表头可能被十万行反复引用，按拼接后的实际字符量控制展开成本。
        private long expandedChars;

        /**
         * 记录当前工作表和表头，供每一条数据行使用。
         *
         * @param index 工作表原始序号
         * @param name 原始工作表名称
         * @param headerRow 表头原始行号
         * @param headers 按列号排列的原始表头
         * @param complexHeader 表头是否存在合并
         * @param hidden 工作表是否隐藏
         */
        public void beginSheet(int index, String name, int headerRow,
                List<RagSpreadsheetParser.Column> headers, boolean complexHeader, boolean hidden) {
            sheetName = name;
            columns = headers;
            complex = complexHeader;
        }

        /**
         * 将每个非空字段按“表头：值”的形式附加到当前原始行。
         *
         * @param sheetIndex 工作表原始序号
         * @param sourceRow 数据行原始行号
         * @param values 按列号排列的单元格值
         * @param hidden 当前数据行是否隐藏
         */
        public void row(int sheetIndex, int sourceRow,
                List<RagSpreadsheetParser.CellValue> values, boolean hidden) {
            if (sourceRow % 1000 == 0) progress.heartbeat("PARSE");
            String title = sheetName + " / 第" + sourceRow + "行";
            StringBuilder text = new StringBuilder();
            text.append("工作表：").append(sheetName).append("\n");
            text.append("来源行：").append(sourceRow).append("\n");
            boolean warning = complex;
            for (int index = 0; index < values.size(); index++) {
                RagSpreadsheetParser.CellValue cell = values.get(index);
                if ("MISSING".equals(cell.type()) || "EMPTY".equals(cell.type())) continue;
                String header = columns.get(index).header();
                if (header.isBlank()) header = "第" + cell.sourceColumn() + "列";
                String content = "DATETIME".equals(cell.type()) ? cell.display() : cell.raw();
                if ("ERROR".equals(cell.type())) content = "单元格读取失败";
                text.append(header).append("：").append(content).append("\n");
                if (!cell.reliable() || !columns.get(index).reliable()) warning = true;
                if (text.length() > MAX_ROW) throw new IllegalArgumentException("表格单行内容过长");
            }
            expandedChars += text.length();
            if (expandedChars > 16L * 1024 * 1024)
                throw new IllegalArgumentException("工作簿生成的检索正文超过 16 Mi 字符，请拆分文件后重新上传");
            String full = text.toString().trim();
            String prefix = "工作表：" + sheetName + "；第" + sourceRow + "行\n";
            String unitKey = "sheet_" + sheetIndex + "_row_" + sourceRow;
            int start = 0;
            while (start < full.length()) {
                int end = Math.min(full.length(), start + MAX_PART);
                if (end < full.length() && Character.isLowSurrogate(full.charAt(end))) end--;
                if (end <= start) throw new IllegalStateException("无法安全切分表格行");
                String part = prefix + full.substring(start, end);
                parts.add(new KnowledgeChunkDraft(part, List.of(sheetName, "第" + sourceRow + "行"),
                        "TABLE_ROW", sourceRow, sourceRow, unitKey, title, full, List.of(), warning));
                start = end;
            }
        }

        /**
         * 工作表完成后不生成额外汇总，避免把自动汇总当作原始数据。
         *
         * @param sheetIndex 工作表原始序号
         * @param rows 已读取的数据行数
         */
        public void endSheet(int sheetIndex, int rows) {}

        /**
         * 空工作表不产生检索分片。
         *
         * @param sheetIndex 工作表原始序号
         * @param name 原始工作表名称
         */
        public void emptySheet(int sheetIndex, String name) {}
    }
}
