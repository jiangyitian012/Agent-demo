package com.aic4j.service.impl.knowledge;

import com.aic4j.model.RagStructuredTable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.ICell;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFSDT;
import org.apache.poi.xwpf.usermodel.XWPFSDTCell;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

/**
 * 按 Word 中的行、列和子表位置读取表格。每份 DOCX 独立创建，禁止跨请求共享。
 * <p>
 * 父单元格只保留自身文字和子表位置。子表独立推断表头、生成分片、判定统计资格。
 * 若把子表数字拼进外层单元格，同一笔数值可能被汇总两次。
 */
final class WordTableReader {
    /** 限制展开深度和全篇预算，防止递归布局或重复表头把小文件展开成超量内容。 */
    private static final int MAX_DEPTH = 8;
    private static final int MAX_CELLS = 1_000_000;
    private static final int MAX_CHARS = 8_000_000;
    private final Output output;
    private int rootCount;
    private int ordinal;
    private int cells;
    private long characters;

    /**
     * 由文档解析器接收结果，图片数、分片序号和章节路径与正文共用。
     */
    interface Output {
        /** @param text 带源位置和本表表头的完整行文本 */
        void row(String text);

        /** @param table 单表独立的结构快照，表号按实际快照写入顺序分配 */
        void table(RagStructuredTable table);

        /** @param message 需要在导入结果中提示的降级原因 */
        void warn(String message);

        /**
         * @param picture 当前行中的嵌入图片
         * @return 本地识别文字，空字符串表示无法识别
         * @throws IOException 本地 OCR 失败
         */
        String recognize(XWPFPicture picture) throws IOException;
    }

    /** @param output 只在本次文档解析期间有效的结果接收器 */
    WordTableReader(Output output) {
        this.output = output;
    }

    /**
     * 入口按原文件顺序给顶层表格编号，空表也占用原来的位置。
     * @param table 正文中遇到的顶层表格
     * @throws IOException 图片读取或识别失败
     */
    void read(XWPFTable table) throws IOException {
        output.warn("Word 表格以首行推断字段，统计仅覆盖结构可靠的独立表格。");
        readTable(table, "Word 表格 " + ++rootCount, 1);
    }

    /** 子表只暂存在当前行内，父行先输出，随后按列号和同一格内的顺序处理子表。 */
    private record Child(XWPFTable table, String source) {}

    /** 结构化原文和用于召回的文字分别存储，图片和位置提示不得参与数值计算。 */
    private record Cell(String value, String searchable, boolean reliable) {}

    /**
     * 首行固定为当前表的候选表头。空表头不能用首条数据替代。
     * @param table 当前表格，不包含父行的成对数据
     * @param source 全文唯一的表格位置
     * @param depth 当前层数，顶层为 1
     * @throws IOException 子表图片读取失败
     */
    private void readTable(XWPFTable table, String source, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("Word 表格嵌套超过 8 层，请拆分文档");
        List<RagStructuredTable.Column> columns = new ArrayList<>();
        List<RagStructuredTable.Row> rows = new ArrayList<>();
        String header = "";
        boolean rectangular = true;
        boolean reliable = true;
        int line = 0;
        for (XWPFTableRow row : table.getRows()) {
            if (++line > 100_001) throw new IllegalArgumentException("Word 表格行数超出处理上限");
            if (row.getCtRow().isSetTrPr() && (row.getCtRow().getTrPr().sizeOfGridBeforeArray() > 0
                    || row.getCtRow().getTrPr().sizeOfGridAfterArray() > 0)) reliable = false;
            List<Child> children = new ArrayList<>();
            List<RagStructuredTable.Cell> values = new ArrayList<>();
            StringBuilder text = new StringBuilder();
            int col = 0;
            // POI 的 getTableCells 会跳过内容控件，使用 ICell 保留表单列的真实位置。
            for (ICell raw : row.getTableICells()) {
                if (++col > 256 || ++cells > MAX_CELLS) throw new IllegalArgumentException("Word 表格列数或单元格总数超限");
                String location = source + "/行" + line + "列" + col;
                Cell cell = readCell(raw, location, children);
                if (cell.value().length() > 32767) throw new IllegalArgumentException("Word 表格单元格内容过长");
                if (!cell.reliable()) reliable = false;
                if (!cell.searchable().isBlank()) text.append("第").append(col).append("列：").append(cell.searchable()).append('\n');
                if (line == 1) columns.add(new RagStructuredTable.Column(col, cell.value(), cell.reliable()));
                else values.add(new RagStructuredTable.Cell(col, cell.value(), cell.reliable()));
            }
            if (line == 1) header = text.toString();
            else {
                if (col != columns.size()) rectangular = false;
                rows.add(new RagStructuredTable.Row(line, List.copyOf(values)));
            }
            if (!text.isEmpty()) {
                String block = source + " 第" + line + "行\n表格表头：\n" + header + "表格行：\n" + text;
                characters += block.length();
                if (characters > MAX_CHARS) throw new IllegalArgumentException("Word 表格展开文字超过 800 万字符");
                output.row(block);
            }
            for (Child child : children) readTable(child.table(), child.source(), depth + 1);
        }
        if (header.isBlank() || columns.isEmpty() || !rectangular || rows.isEmpty()) {
            output.warn("Word 表格缺少表头、数据行或行列不规则，仅用于内容召回。");
            return;
        }
        if (!reliable) output.warn("Word 表格含合并、嵌套、控件或图片，该表不能精确统计，子表独立判断。");
        output.table(new RagStructuredTable(source, ordinal++, 1, List.copyOf(columns), List.copyOf(rows), reliable));
    }

    /**
     * 按单元格正文顺序区分文字、内容控件与嵌套表，避免递归取全文造成数字混入。
     * @param raw 当前列的 Word 原始单元格或内容控件
     * @param location 包含父表、行号和列号的位置
     * @param children 当前行等待解析的子表
     * @return 独立原文、召回文本与可统计标识
     * @throws IOException 图片处理失败
     */
    private Cell readCell(ICell raw, String location, List<Child> children) throws IOException {
        if (raw instanceof XWPFSDTCell control) {
            String value = control.getContent().getText();
            return new Cell(value, value, false);
        }
        if (!(raw instanceof XWPFTableCell cell)) {
            output.warn("Word 表格含未知单元格，已保留列位置并禁用该表统计。");
            return new Cell("", "", false);
        }
        var properties = cell.getCTTc().getTcPr();
        boolean reliable = properties == null || !(properties.isSetGridSpan()
                || properties.isSetHMerge() || properties.isSetVMerge());
        List<String> plain = new ArrayList<>();
        List<String> content = new ArrayList<>();
        int index = 0;
        for (IBodyElement item : cell.getBodyElements()) {
            if (item instanceof XWPFTable nested) {
                reliable = false;
                String source = location + "/子表" + ++index;
                children.add(new Child(nested, source));
                content.add("见" + source);
            } else if (item instanceof XWPFParagraph paragraph) {
                String value = paragraph.getText();
                if (!value.isBlank()) {
                    plain.add(value);
                    content.add(value.strip());
                }
                if (readPictures(paragraph, content)) reliable = false;
            } else if (item instanceof XWPFSDT control) {
                reliable = false;
                content.add(control.getContent().getText());
            } else {
                reliable = false;
                output.warn("单元格含未识别的正文对象，已保留可读部分。");
            }
        }
        return new Cell(String.join("\n", plain), String.join("\n", content), reliable);
    }

    /**
     * @param paragraph 单元格内的普通段落
     * @param content 只将图片文字追加到检索文本，不写入数值列
     * @return 是否含图形或对象，调用方据此禁用精确统计
     * @throws IOException 嵌入图片识别失败
     */
    private boolean readPictures(XWPFParagraph paragraph, List<String> content) throws IOException {
        boolean found = false;
        for (XWPFRun run : paragraph.getRuns()) {
            if (run.getCTR().sizeOfObjectArray() > 0 || run.getCTR().sizeOfPictArray() > 0
                    || run.getCTR().sizeOfDrawingArray() > 0) found = true;
            for (XWPFPicture picture : run.getEmbeddedPictures()) {
                found = true;
                String text = output.recognize(picture);
                if (!text.isBlank()) content.add("图片：" + text);
            }
        }
        return found;
    }
}
