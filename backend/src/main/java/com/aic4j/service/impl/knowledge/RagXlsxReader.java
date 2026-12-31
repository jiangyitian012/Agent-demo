package com.aic4j.service.impl.knowledge;

import com.aic4j.service.impl.knowledge.RagSpreadsheetParser.CellValue;
import com.aic4j.service.impl.knowledge.RagSpreadsheetParser.Column;
import com.aic4j.service.impl.knowledge.RagSpreadsheetParser.Visitor;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipFile;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.model.SharedStrings;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * 通过 POI 事件接口逐行读 XLSX。每个文件创建一个实例，日期系统、共享字符串和计数不跨任务。
 * <p>第一遍检查工作表尾部的合并区域和隐藏状态，第二遍读原始单元格。
 * 保留 XML 中的数字字符串及公式缓存，避免格式化、浮点运算或执行公式改变统计依据。
 */
final class RagXlsxReader {
    private final DataFormatter formatter = new DataFormatter(Locale.ROOT);
    private final Set<String> hiddenSheets = new HashSet<String>();
    private boolean date1904;
    private SharedStrings strings;
    private StylesTable styles;
    private int rows;
    private int cells;
    private int elements;
    private long expandedText;

    /**
     * 以只读方式打开限额内的临时压缩文件，避免 POI 为输入流缓存全部解压内容。
     *
     * @param input 已检查文件大小和签名的上传流
     * @param visitor 按原始顺序消费行的分片或快照写入器
     * @throws IOException 压缩包、样式或工作表无法读取
     */
    void parse(InputStream input, Visitor visitor) throws IOException {
        Path file = Files.createTempFile("aic4j-rag-", ".xlsx");
        try {
            try (java.io.OutputStream output = Files.newOutputStream(file)) {
                long length = input.transferTo(output);
                if (length > 32L * 1024 * 1024) throw new IllegalArgumentException("工作簿超过 32 MB");
            }
            // 限制解压体积和共享字符串表。POI 本身的压缩比保护仍然生效。
            try (ZipFile zip = new ZipFile(file.toFile())) {
                long size = 0;
                var entries = zip.entries();
                if (zip.size() > 2048) throw new IllegalArgumentException("工作簿内部文件过多");
                while (entries.hasMoreElements()) {
                    var entry = entries.nextElement();
                    long length = entry.getSize();
                    if (length < 0 || length > 256L * 1024 * 1024 || (size += length) > 256L * 1024 * 1024)
                        throw new IllegalArgumentException("工作簿解压后超过 256 MB");
                    if ((entry.getName().endsWith("sharedStrings.xml") && length > 32L * 1024 * 1024)
                            || (entry.getName().endsWith("styles.xml") && length > 4L * 1024 * 1024))
                        throw new IllegalArgumentException("工作簿共享文本或样式过大");
                }
            }
            try (OPCPackage pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
                XSSFReader book = new XSSFReader(pkg);
                styles = book.getStylesTable();
                strings = new ReadOnlySharedStringsTable(pkg, false);
                read(book.getWorkbookData(), new Layout());
                XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) book.getSheetsData();
                int index = 0;
                while (sheets.hasNext()) {
                    if (index >= 128) throw new IllegalArgumentException("工作表超过 128 张");
                    Layout layout = new Layout();
                    read(sheets.next(), layout);
                    String name = sheets.getSheetName();
                    SheetRows sheet = new SheetRows(index, name, layout, visitor);
                    read(sheets.getSheetPart().getInputStream(), sheet);
                    if (sheet.width == 0) visitor.emptySheet(index, name);
                    else visitor.endSheet(index, sheet.count);
                    index++;
                }
            }
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("工作簿解析失败，请检查文件、加密状态和内部格式", error);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /**
     * 禁用文档类型声明，使用 POI 安全 XML 读取器处理一个组件，用完立即关闭流。
     *
     * @param stream 工作簿或单个工作表的 XML 输入流
     * @param handler 当前阶段接收器
     * @throws Exception 无法安全解析组件
     */
    private void read(InputStream stream, DefaultHandler handler) throws Exception {
        try (InputStream input = stream) {
            XMLReader reader = XMLHelper.newXMLReader();
            reader.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            reader.setContentHandler(handler);
            reader.parse(new InputSource(input));
        }
    }

    /** 探测日期起点、隐藏工作表和合并单元格，合并区域不复制虚构值。 */
    private final class Layout extends DefaultHandler {
        private boolean merged;
        // 按真正携带值的单元格计算最大列，忽略只设置了样式的空白尾列。
        private int column;
        private int dataWidth;

        /** 从工作簿属性、工作表和合并区域的起始标签读取布局信息。 */
        @Override
        public void startElement(String uri, String name, String qName, Attributes attrs) {
            if ("workbookPr".equals(name)) date1904 = flag(attrs.getValue("date1904"));
            if ("sheet".equals(name) && attrs.getValue("state") != null && !"visible".equals(attrs.getValue("state")))
                hiddenSheets.add(attrs.getValue("name"));
            if ("mergeCell".equals(name)) merged = true;
            if ("row".equals(name)) column = 0;
            if ("c".equals(name)) {
                if (++elements > 1_050_000) throw new IllegalArgumentException("工作簿物理单元格过多");
                String coordinate = attrs.getValue("r");
                column = coordinate == null ? column + 1 : new CellReference(coordinate).getCol() + 1;
                if (column < 1 || column > 256) throw new IllegalArgumentException("工作表列号超出范围");
            }
            if ("v".equals(name) || "is".equals(name) || "f".equals(name))
                dataWidth = Math.max(dataWidth, column);
        }
    }

    /** 兼容 OOXML 规范中的两种布尔真值写法。 */
    private boolean flag(String value) {
        return "1".equals(value) || "true".equals(value);
    }

    /** 单张工作表只保留当前行，按列号补齐缺失值，越界或重复坐标直接中止。 */
    private final class SheetRows extends DefaultHandler {
        private final List<CellValue> row = new ArrayList<CellValue>();
        private final int index;
        private final String title;
        private final Layout layout;
        private final Visitor visitor;
        private int width;
        private final List<String> headerLabels = new ArrayList<String>();
        private int count;
        private int position;
        private int column;
        private int style;
        private boolean hidden;
        private boolean formula;
        private boolean hasValue;
        private boolean phonetic;
        private String type;
        private StringBuilder active;
        private final StringBuilder expression = new StringBuilder();
        private final StringBuilder value = new StringBuilder();

        /** 保存来源工作表、布局与行接收器，计数按表独立。 */
        SheetRows(int index, String title, Layout layout, Visitor visitor) {
            this.index = index;
            this.title = title;
            this.layout = layout;
            this.visitor = visitor;
        }

        /** 行号、列号优先取文件中的实际坐标，缺省时只允许顺序递增。 */
        @Override
        public void startElement(String uri, String name, String qName, Attributes attrs) {
            String ref = attrs.getValue("r");
            if ("row".equals(name)) {
                row.clear();
                int next = ref == null ? position + 1 : Integer.parseInt(ref);
                if (next <= position || next > 1_048_576) throw new IllegalArgumentException("工作表行号异常");
                position = next;
                hidden = flag(attrs.getValue("hidden"));
            } else if ("c".equals(name)) {
                CellReference address = ref == null ? null : new CellReference(ref);
                column = address == null ? row.size() + 1 : address.getCol() + 1;
                if (column > 256 || column <= row.size() || position < 1
                        || (address != null && address.getRow() + 1 != position))
                    throw new IllegalArgumentException("工作表列号或单元格坐标异常");
                style = attrs.getValue("s") == null ? 0 : Integer.parseInt(attrs.getValue("s"));
                type = attrs.getValue("t");
                formula = false;
                hasValue = false;
                value.setLength(0);
                expression.setLength(0);
            } else if ("f".equals(name)) {
                formula = true;
                active = expression;
            } else if ("rPh".equals(name)) phonetic = true;
            else if ("v".equals(name) || ("t".equals(name) && "inlineStr".equals(type) && !phonetic)) {
                hasValue = true;
                active = value;
            }
        }

        /** SAX 可能分多次返回同一段文字，逐块拼接并在追加前检查上限。 */
        @Override
        public void characters(char[] chars, int start, int length) {
            if (active == null) return;
            if (active.length() + length > 32767) throw new IllegalArgumentException("单元格内容过长");
            active.append(chars, start, length);
        }

        /** 收尾时按物理坐标补齐缺列。结束一行后立即交给写入器。 */
        @Override
        public void endElement(String uri, String name, String qName) {
            if ("t".equals(name) || "v".equals(name) || "f".equals(name)) active = null;
            else if ("rPh".equals(name)) phonetic = false;
            else if ("c".equals(name)) {
                fill(column - 1);
                CellValue cell = convert();
                expandedText += cell.raw().length() + cell.display().length() + cell.formula().length();
                if (expandedText > 64L * 1024 * 1024 || cell.raw().length() > 32767 || cell.display().length() > 32767)
                    throw new IllegalArgumentException("单元格展开后内容过长");
                row.add(cell);
            } else if ("row".equals(name)) emit();
        }

        /** 空白单元格有坐标；缺失单元格没有 XML 节点，二者分别标记。 */
        private void fill(int length) {
            while (row.size() < length) row.add(new CellValue(row.size() + 1, "MISSING", "", "", null, null, "", true));
        }

        /** 首个有效行作为表头；合并、重复标题和无法对应的额外列不静默转成有效数据。 */
        private void emit() {
            boolean present = false;
            for (CellValue cell : row) {
                if (!cell.raw().isBlank() || !cell.reliable()) present = true;
            }
            if (!present) return;
            if (width == 0) {
                // 首行可能只是横跨多列的标题。保留后续列，绝不把未知列归到第一列。
                boolean incomplete = layout.dataWidth > row.size();
                width = Math.max(row.size(), layout.dataWidth);
                fill(width);
                List<Column> headers = new ArrayList<Column>();
                Set<String> names = new HashSet<String>();
                for (CellValue cell : row) {
                    String name = cell.display();
                    headerLabels.add(name);
                    headers.add(new Column(cell.sourceColumn(), name, cell.reliable() && !name.isBlank() && names.add(name)));
                }
                visitor.beginSheet(index, title, position, headers, layout.merged || incomplete, hiddenSheets.contains(title));
                return;
            }
            if (++rows > 100_000 || (cells += width) > 1_000_000)
                throw new IllegalArgumentException("工作簿有效行或单元格超过上限");
            for (int i = width; i < row.size(); i++) {
                CellValue extra = row.get(i);
                if (!extra.raw().isBlank() || !extra.reliable()) throw new IllegalArgumentException("数据列超出表头范围");
            }
            fill(width);
            // 多页报表常把表头重复插入数据行。保留原始坐标和文本，但整行不得用于精确统计。
            boolean repeated = true;
            for (int i = 0; i < width; i++) {
                if (!row.get(i).display().equals(headerLabels.get(i))) {
                    repeated = false;
                    break;
                }
            }
            if (repeated) {
                for (int i = 0; i < width; i++) {
                    CellValue original = row.get(i);
                    row.set(i, new CellValue(original.sourceColumn(), original.type(), original.raw(),
                            original.display(), original.number(), original.dateTime(), original.formula(), false));
                }
            }
            visitor.row(index, position, List.copyOf(row.subList(0, width)), hidden);
            count++;
        }

        /**
         * 根据显式类型解析原值。数值读取十进制原文，显示与日期才使用 POI 的格式化结果。
         *
         * @return 公式、错误、超出 Excel 有效精度的值一律禁止作为可靠精确统计依据
         */
        private CellValue convert() {
            String raw = value.toString();
            String fx = expression.toString();
            if (!hasValue) return new CellValue(column, "EMPTY", "", "", null, null, fx, !formula);
            if ("s".equals(type)) raw = strings.getItemAt(Integer.parseInt(raw)).getString();
            if ("s".equals(type) || "inlineStr".equals(type) || "str".equals(type))
                return new CellValue(column, "TEXT", raw, raw, null, null, fx, !formula);
            if ("b".equals(type)) return new CellValue(column, "BOOLEAN", String.valueOf(flag(raw)),
                    flag(raw) ? "TRUE" : "FALSE", null, null, fx, !formula && List.of("0","1","true","false").contains(raw));
            if ("e".equals(type) || (type != null && !"n".equals(type)) || raw.isEmpty())
                return new CellValue(column, "ERROR", raw, raw, null, null, fx, false);
            BigDecimal decimal = new BigDecimal(raw);
            double number = decimal.doubleValue();
            if (!Double.isFinite(number) || Math.abs((long) decimal.scale()) > 400)
                throw new IllegalArgumentException("单元格数值超出范围");
            XSSFCellStyle format = styles == null ? null : styles.getStyleAt(style);
            int code = format == null ? 0 : format.getDataFormat();
            String pattern = format == null ? "General" : format.getDataFormatString();
            String display = formatter.formatRawCellContents(number, code, pattern, date1904);
            if (DateUtil.isADateFormat(code, pattern) && DateUtil.isValidExcelDate(number)) {
                var date = DateUtil.getLocalDateTime(number, date1904);
                boolean valid = date != null && date.getYear() <= 9999 && (date1904 || (long) number != 60);
                return new CellValue(column, "DATETIME", raw, display, null, valid ? date : null, fx, !formula && valid);
            }
            boolean reliable = decimal.stripTrailingZeros().precision() <= 15 && decimal.abs().compareTo(BigDecimal.TEN.pow(15)) < 0;
            return new CellValue(column, "NUMBER", raw, display, decimal, null, fx, reliable && !formula);
        }
    }
}
