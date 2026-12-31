package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import com.aic4j.model.RagStructuredTable;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.hwpf.usermodel.Picture;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

/**
 * 自动解析 TXT、Markdown、Word 和图片文件，按自然内容块生成知识分片。
 *
 * <p>Word 表格保留表头和行列文字；简单矩形表格可生成解析快照，合并或含图片
 * 的不可靠结构禁止精确统计。图片使用本地 OCR 并附带质量提示。
 */
@Component
public class RagDocumentParser {
    private static final int MAX_CHARS = 8_000_000;
    private static final int MAX_PART = 500;
    private static final int MAX_IMAGES = 30;
    private static final long MAX_IMAGE_PIXELS = 20_000_000L;
    private static final java.util.regex.Pattern MARKDOWN_HEADING =
            java.util.regex.Pattern.compile("^ {0,3}(#{1,6})[ \\t]+(.+?)[ \\t]*$");
    private static final java.util.regex.Pattern MARKDOWN_LIST =
            java.util.regex.Pattern.compile("^\\s*(?:[-+*]|[0-9]+[.)])[ \\t]+.*");
    private final RagLocalOcr ocr;

    /**
     * 注入本地 OCR 服务，图片识别在独立进程和临时目录中执行。
     *
     * @param ocr 本地 OCR 执行器
     */
    public RagDocumentParser(RagLocalOcr ocr) {
        this.ocr = ocr;
    }

    /**
     * 根据扩展名和文件内容自动选择文本、Word 或图片识别方式。
     *
     * @param bytes 已通过文件大小限制的原始内容
     * @param filename 原始文件名称，用于选择解析适配器
     * @return 包含知识分片及质量提示的结果
     * @throws IOException 文件解析、图片解码或本地 OCR 失败时抛出
     */
    public Result parse(byte[] bytes, String filename) throws IOException {
        if (bytes == null || bytes.length == 0 || filename == null)
            throw new IllegalArgumentException("文档内容为空");
        String name = filename.toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".csv")) return csv(bytes);
        if (name.endsWith(".txt")) return plain(bytes);
        if (name.endsWith(".md")) return markdown(bytes);
        if (name.endsWith(".docx")) return docx(bytes);
        if (name.endsWith(".doc")) return doc(bytes);
        if (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")) return image(bytes);
        throw new IllegalArgumentException("文档类型暂不支持自动解析");
    }

    /**
     * 在任务独占目录中识别独立图片；无文字或图片无法解码时不生成成功草稿。
     *
     * @param bytes 原始图片内容
     * @return OCR 分片和明确标注识别误差的提示
     * @throws IOException 图片解码或 OCR 失败时抛出
     */
    private Result image(byte[] bytes) throws IOException {
        Path folder = Files.createTempDirectory("aic4j-rag-image-");
        try {
            String text = recognizePicture(bytes, folder, 1);
            if (text.isBlank()) throw new IllegalArgumentException("图片未识别到可检索文字");
            List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
            addBlock(parts, text, "OCR", 1, true);
            return new Result(List.copyOf(parts), List.of("图片内容使用本地 OCR，识别文字和数字可能存在误差。"));
        } finally {
            clean(folder);
        }
    }

    /**
     * 使用严格字符解码自动识别文本文件，并按段落边界生成分片。
     *
     * @param bytes 原始文本文件字节
     * @return 段落分片与可选编码提示
     */
    private Result plain(byte[] bytes) {
        List<String> warnings = new ArrayList<String>();
        String text = normalizedText(bytes, warnings);
        List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
        int sequence = 0;
        String question = null;
        RagHeadingPath path = new RagHeadingPath();
        for (String paragraph : text.split("\\n\\s*\\n")) {
            String value = paragraph.trim();
            if (value.isEmpty()) continue;
            // 仅在明确的问答标识相邻时配对，不能把普通疑问与下一段任意文字拼接。
            if (question != null) {
                if (value.matches("(?is)^(?:答|答案|A|Answer)\\s*[:：].+")) {
                    int before = parts.size();
                    addBlock(parts, question + "\n\n" + value, "QA", ++sequence, false);
                    path.attach(parts, before);
                    question = null;
                    continue;
                }
                int before = parts.size();
                addBlock(parts, question, "PARAGRAPH", ++sequence, false);
                path.attach(parts, before);
                question = null;
            }
            if (value.matches("(?i)^(?:问|问题|Q|Question)\\s*[:：].+")) {
                question = value;
                continue;
            }
            String type = "PARAGRAPH";
            if (value.length() <= 150 && value.matches("^第[零一二三四五六七八九十百千0-9]+[章节条].*")) {
                type = "HEADING";
                path.update(value.contains("章") ? 1 : value.contains("节") ? 2 : 3, value);
            }
            int before = parts.size();
            addBlock(parts, value, type, ++sequence, false);
            path.attach(parts, before);
        }
        if (question != null) {
            int before = parts.size();
            addBlock(parts, question, "PARAGRAPH", ++sequence, false);
            path.attach(parts, before);
        }
        if (parts.isEmpty()) throw new IllegalArgumentException("文档没有可检索文字");
        return new Result(List.copyOf(parts), List.copyOf(warnings));
    }

    /**
     * 用 Apache Commons CSV 按 RFC 4180 规则处理逗号、引号、转义与单元格内换行。
     * <p>CSV 没有可靠的类型声明，保留所有原值为文本，不把编号、前导零或公式转换为数字。
     *
     * @param bytes 通过大小和类型校验的原始文件
     * @return 原始行列、父行与检索分片
     * @throws IOException 编码或 CSV 解析错误
     */
    private Result csv(byte[] bytes) throws IOException {
        List<String> warnings = new ArrayList<String>();
        String text = decode(bytes, warnings);
        if (text.length() > MAX_CHARS || text.indexOf('\0') >= 0) throw new IllegalArgumentException("CSV 文本长度或编码无效");
        List<RagStructuredTable.Column> columns = new ArrayList<RagStructuredTable.Column>();
        List<RagStructuredTable.Row> rows = new ArrayList<RagStructuredTable.Row>();
        List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
        int line = 1;
        int chars = 0;
        try (var records = org.apache.commons.csv.CSVParser.parse(text, org.apache.commons.csv.CSVFormat.RFC4180)) {
            for (var record : records) {
                int start = line;
                line = Math.toIntExact(records.getCurrentLineNumber()) + 1;
                if (record.size() < 1 || record.size() > 256) throw new IllegalArgumentException("CSV 列数无效");
                if (columns.isEmpty()) {
                    if (record.size() == 1) throw new IllegalArgumentException("CSV 未检测到逗号分隔的列");
                    java.util.Set<String> names = new java.util.HashSet<String>();
                    for (String field : record) {
                        if (field.isBlank() || field.length() > 1024 || !names.add(field))
                            throw new IllegalArgumentException("CSV 表头缺失、重复或过长");
                        columns.add(new RagStructuredTable.Column(columns.size() + 1, field, true));
                    }
                    continue;
                }
                if (record.size() != columns.size()) throw new IllegalArgumentException("CSV 第" + start + "行与表头列数不一致");
                if (rows.size() >= 100000 || (long) (rows.size() + 1) * columns.size() > 1000000)
                    throw new IllegalArgumentException("CSV 行数或单元格数超出限制");
                List<RagStructuredTable.Cell> cells = new ArrayList<RagStructuredTable.Cell>();
                StringBuilder content = new StringBuilder("CSV 原始行：" + start + "\n");
                for (int col = 0; col < record.size(); col++) {
                    String value = record.get(col);
                    if (value.length() > 32767) throw new IllegalArgumentException("CSV 单元格过长");
                    cells.add(new RagStructuredTable.Cell(col + 1, value, true));
                    content.append(columns.get(col).header()).append("：").append(value).append('\n');
                }
                chars += content.length();
                if (chars > MAX_CHARS || content.length() > 100000) throw new IllegalArgumentException("CSV 展开后超过处理上限");
                rows.add(new RagStructuredTable.Row(start, List.copyOf(cells)));
                addBlock(parts, content.toString(), "TABLE_ROW", start, false);
            }
        } catch (java.io.UncheckedIOException error) {
            throw new IllegalArgumentException("CSV 引号、转义或换行格式无效");
        }
        if (rows.isEmpty()) throw new IllegalArgumentException("CSV 没有有效的数据行");
        return new Result(List.copyOf(parts), List.copyOf(warnings),
                List.of(new RagStructuredTable("CSV", 0, 1, List.copyOf(columns), List.copyOf(rows), true)));
    }

    /**
     * 统一检查解码后的文本长度与控制字符，供纯文本和 Markdown 共用。
     *
     * @param bytes 原始文本字节
     * @param warnings 接收编码推断提示
     * @return 换行格式统一后的原始文字
     */
    private String normalizedText(byte[] bytes, List<String> warnings) {
        String text = decode(bytes, warnings).replace("\r\n", "\n").replace('\r', '\n');
        if (text.length() > MAX_CHARS) throw new IllegalArgumentException("文档文字超过处理上限");
        int controls = 0;
        for (int index = 0; index < text.length(); index++) {
            char value = text.charAt(index);
            if (Character.isISOControl(value) && value != '\n' && value != '\t') controls++;
        }
        if (controls > 0) throw new IllegalArgumentException("文本包含无法识别的控制字符");
        return text;
    }

    /**
     * 按 Markdown 标题、列表、普通段落和代码围栏组织原文，再在块内切分。
     *
     * <p>标题路径写入每个子片的元数据；代码围栏内部的井号和空行不会被误当作标题。
     * 无法确认的未闭合代码围栏作为原文保留并给出提示。
     *
     * @param bytes 原始 Markdown 字节
     * @return 带标题路径和质量提示的分片结果
     */
    private Result markdown(byte[] bytes) {
        List<String> warnings = new ArrayList<String>();
        String text = normalizedText(bytes, warnings);
        List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
        List<String> headings = new ArrayList<String>();
        for (int level = 0; level < 6; level++) headings.add("");
        StringBuilder block = new StringBuilder();
        String blockType = "MARKDOWN_PARAGRAPH";
        String fence = null;
        int[] sequence = new int[] {0};
        for (String line : text.split("\n", -1)) {
            if (fence != null) {
                appendLine(block, line);
                if (isClosingFence(line, fence)) {
                    flushMarkdown(parts, block, headings, "MARKDOWN_CODE", sequence, false);
                    fence = null;
                }
                continue;
            }
            String marker = fencePrefix(line);
            if (marker != null) {
                flushMarkdown(parts, block, headings, blockType, sequence, false);
                fence = marker;
                appendLine(block, line);
                continue;
            }
            java.util.regex.Matcher heading = MARKDOWN_HEADING.matcher(line);
            if (heading.matches()) {
                flushMarkdown(parts, block, headings, blockType, sequence, false);
                int level = heading.group(1).length() - 1;
                String title = heading.group(2).trim().replaceFirst("\\s+#+\\s*$", "").trim();
                if (title.length() > 200) throw new IllegalArgumentException("Markdown 标题过长");
                headings.set(level, title);
                for (int child = level + 1; child < headings.size(); child++) headings.set(child, "");
                appendLine(block, line);
                flushMarkdown(parts, block, headings, "MARKDOWN_HEADING", sequence, false);
                blockType = "MARKDOWN_PARAGRAPH";
            } else if (line.isBlank()) {
                flushMarkdown(parts, block, headings, blockType, sequence, false);
                blockType = "MARKDOWN_PARAGRAPH";
            } else {
                boolean listItem = MARKDOWN_LIST.matcher(line).matches();
                if (listItem) {
                    flushMarkdown(parts, block, headings, blockType, sequence, false);
                    blockType = "MARKDOWN_LIST_ITEM";
                }
                appendLine(block, line);
            }
        }
        if (fence != null) {
            addWarning(warnings, "Markdown 存在未闭合的代码围栏，已按原文保留。");
            flushMarkdown(parts, block, headings, "MARKDOWN_CODE", sequence, true);
        } else flushMarkdown(parts, block, headings, blockType, sequence, false);
        if (parts.isEmpty()) throw new IllegalArgumentException("Markdown 没有可检索文字");
        return new Result(List.copyOf(parts), List.copyOf(warnings));
    }

    /**
     * 将一行追加到当前 Markdown 内容块，保留行间换行。
     *
     * @param block 当前内容块缓冲
     * @param line 待追加的原始行
     */
    private void appendLine(StringBuilder block, String line) {
        if (block.length() > 0) block.append('\n');
        block.append(line);
    }

    /**
     * 保存当前 Markdown 块及其标题路径，完成后清空缓冲。
     *
     * @param parts 接收生成分片的列表
     * @param block 当前内容块缓冲
     * @param headings 六级标题的当前路径
     * @param type 内容块类型
     * @param sequence 全局内容块序号
     * @param warning 是否存在识别质量提示
     */
    private void flushMarkdown(List<KnowledgeChunkDraft> parts, StringBuilder block,
            List<String> headings, String type, int[] sequence, boolean warning) {
        String text = block.toString().trim();
        block.setLength(0);
        if (text.isEmpty()) return;
        if (text.length() > 1_000_000) throw new IllegalArgumentException("Markdown 内容块过长");
        List<String> path = new ArrayList<String>();
        for (String heading : headings) if (!heading.isBlank()) path.add(heading);
        String title = path.isEmpty() ? "Markdown 内容第" + (sequence[0] + 1) + "块" : String.join(" / ", path);
        if (title.length() > 500) throw new IllegalArgumentException("Markdown 标题路径过长");
        String key = "markdown_block_" + ++sequence[0];
        for (String piece : RagTextSplitter.split(text, MAX_PART)) {
            parts.add(new KnowledgeChunkDraft(piece, List.copyOf(path), type, sequence[0], sequence[0],
                    key, title, text, List.of(), warning));
        }
    }

    /**
     * 识别至多三个前导空格后的反引号或波浪号代码围栏。
     *
     * @param line 原始行
     * @return 围栏标记；不是围栏时返回 NULL
     */
    private String fencePrefix(String line) {
        int index = 0;
        while (index < line.length() && index < 4 && line.charAt(index) == ' ') index++;
        if (index > 3 || index >= line.length()) return null;
        char character = line.charAt(index);
        if (character != '`' && character != '~') return null;
        int end = index;
        while (end < line.length() && line.charAt(end) == character) end++;
        int count = end - index;
        if (count < 3) return null;
        if (count > 64) throw new IllegalArgumentException("Markdown 代码围栏过长");
        return line.substring(index, end);
    }

    /**
     * 判断当前行是否为与起始标记相同类型、长度足够且没有额外内容的结束围栏。
     *
     * @param line 待读取的原始行
     * @param opening 起始围栏标记
     * @return 符合结束围栏规则时为 true
     */
    private boolean isClosingFence(String line, String opening) {
        String marker = fencePrefix(line);
        return marker != null && marker.charAt(0) == opening.charAt(0)
                && marker.length() >= opening.length() && line.trim().substring(marker.length()).isBlank();
    }

    /**
     * 使用 BOM 或严格 UTF-8 解码；UTF-8 不成立时尝试严格 GB18030 并保留提示。
     *
     * @param bytes 原始文本字节
     * @param warnings 接收编码推断提示
     * @return 已解码文本
     */
    private String decode(byte[] bytes, List<String> warnings) {
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xfe)
            return decodeStrict(bytes, 2, StandardCharsets.UTF_16LE);
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0xfe && (bytes[1] & 0xff) == 0xff)
            return decodeStrict(bytes, 2, StandardCharsets.UTF_16BE);
        int offset = bytes.length >= 3 && (bytes[0] & 0xff) == 0xef && (bytes[1] & 0xff) == 0xbb
                && (bytes[2] & 0xff) == 0xbf ? 3 : 0;
        try {
            return decodeStrict(bytes, offset, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalidUtf8) {
            if (offset > 0) throw invalidUtf8;
            String result = decodeStrict(bytes, 0, Charset.forName("GB18030"));
            warnings.add("文本按 GB18030 编码解析，请核对特殊字符。");
            return result;
        }
    }

    /**
     * 严格解码字节，遇到无效字符立即失败，避免自动替换导致数据丢失。
     *
     * @param bytes 原始字节
     * @param offset 跳过的 BOM 长度
     * @param charset 待使用的字符集
     * @return 解码结果
     */
    private String decodeStrict(byte[] bytes, int offset, Charset charset) {
        try {
            CharBuffer result = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset));
            return result.toString();
        } catch (CharacterCodingException error) {
            throw new IllegalArgumentException("文档编码无法识别", error);
        }
    }

    /**
     * 按正文顺序解析 DOCX 的段落、表格和嵌入图片。
     *
     * @param bytes DOCX 文件字节
     * @return 分片及文档结构质量提示
     * @throws IOException 文档或图片处理失败时抛出
     */
    private Result docx(byte[] bytes) throws IOException {
        if (bytes.length < 4 || bytes[0] != 0x50 || bytes[1] != 0x4b)
            throw new IllegalArgumentException("文件内容与 DOCX 格式不一致");
        Path folder = Files.createTempDirectory("aic4j-rag-word-");
        List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
        List<String> warnings = new ArrayList<String>();
        List<RagStructuredTable> tables = new ArrayList<RagStructuredTable>();
        int[] order = new int[] {0};
        int[] images = new int[] {0};
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            RagHeadingPath headings = new RagHeadingPath();
            for (IBodyElement element : document.getBodyElements()) {
                int before = parts.size();
                if (element instanceof XWPFParagraph) {
                    XWPFParagraph source = (XWPFParagraph) element;
                    int level = headingLevel(source);
                    if (level > 0) headings.update(level, source.getText());
                    paragraph(source, folder, order, images, parts, warnings);
                } else if (element instanceof XWPFTable) {
                    table((XWPFTable) element, folder, order, images, parts, warnings, tables);
                } else {
                    throw new IllegalArgumentException("Word 包含暂不支持的正文结构");
                }
                headings.attach(parts, before);
            }
        } finally {
            clean(folder);
        }
        if (parts.isEmpty()) throw new IllegalArgumentException("Word 文档没有可检索内容");
        return new Result(List.copyOf(parts), List.copyOf(warnings), List.copyOf(tables));
    }

    /**
     * 按 Word 大纲级别、内置标题样式或中文样式名识别标题。
     *
     * @param paragraph 当前段落
     * @return 1 至 9 级标题，0 表示没有明确标题信息
     */
    private int headingLevel(XWPFParagraph paragraph) {
        var properties = paragraph.getCTP().getPPr();
        if (properties != null && properties.isSetOutlineLvl()) {
            int level = properties.getOutlineLvl().getVal().intValue();
            if (level >= 0 && level < 9) return level + 1;
        }
        String name = paragraph.getStyle();
        if (name == null) return 0;
        var styles = paragraph.getDocument().getStyles();
        var style = styles == null ? null : styles.getStyle(name);
        if (style != null && style.getName() != null) name = style.getName();
        var match = java.util.regex.Pattern.compile("(?i)^(?:heading|标题)\\s*([1-9])$").matcher(name.trim());
        return match.matches() ? Integer.parseInt(match.group(1)) : 0;
    }

    /**
     * 读取段落文字与其中的嵌入图片，按原段落顺序生成内容块。
     *
     * @param paragraph 当前段落
     * @param folder 本次任务的临时目录
     * @param order 内容块序号
     * @param images 已处理图片数
     * @param parts 接收分片的列表
     * @param warnings 接收质量提示的列表
     * @throws IOException 图片解码或 OCR 失败时抛出
     */
    private void paragraph(XWPFParagraph paragraph, Path folder, int[] order, int[] images,
            List<KnowledgeChunkDraft> parts, List<String> warnings) throws IOException {
        String text = paragraph.getText();
        String type = headingLevel(paragraph) > 0 ? "HEADING" : paragraph.getNumID() != null ? "LIST" : "PARAGRAPH";
        if (text != null && !text.isBlank()) addBlock(parts, text.trim(), type, ++order[0], false);
        for (XWPFRun run : paragraph.getRuns()) {
            if (run.getCTR().sizeOfObjectArray() > 0 || run.getCTR().sizeOfPictArray() > 0
                    || (run.getCTR().sizeOfDrawingArray() > 0 && run.getEmbeddedPictures().isEmpty()))
                addWarning(warnings, "Word 含未识别的图形或嵌入对象，部分内容可能无法检索。");
            for (XWPFPicture picture : run.getEmbeddedPictures()) {
                if (++images[0] > MAX_IMAGES) throw new IllegalArgumentException("Word 图片数量超过处理上限");
                String recognized = recognizePicture(picture.getPictureData().getData(), folder, images[0]);
                addWarning(warnings, "Word 图片使用本地 OCR，关键数字可能需要核对。");
                if (!recognized.isBlank()) addBlock(parts, recognized, "OCR", ++order[0], true);
                else addWarning(warnings, "部分 Word 图片未识别到文字，图片内容可能无法检索。");
            }
        }
    }

    /**
     * 以表头和原始列号组织 Word 表格行；不推断跨页表格和业务字段含义。
     *
     * @param table 当前表格
     * @param folder 本次任务的临时目录
     * @param order 内容块序号
     * @param images 已处理图片数
     * @param parts 接收分片的列表
     * @param warnings 接收质量提示的列表
     * @param tables 接收结构化表格快照的列表
     * @throws IOException 图片识别失败时抛出
     */
    private void table(XWPFTable table, Path folder, int[] order, int[] images,
            List<KnowledgeChunkDraft> parts, List<String> warnings, List<RagStructuredTable> tables) throws IOException {
        addWarning(warnings, "Word 表格以首行推断字段；统计仅覆盖解析快照，不能保证源文档理解无误。");
        String header = "";
        int rowIndex = 0;
        int sourceRow = 0;
        int width = -1;
        boolean reliable = true;
        boolean rectangular = true;
        List<RagStructuredTable.Column> columns = new ArrayList<RagStructuredTable.Column>();
        List<RagStructuredTable.Row> structuredRows = new ArrayList<RagStructuredTable.Row>();
        for (XWPFTableRow row : table.getRows()) {
            sourceRow++;
            if (sourceRow > 100_001) throw new IllegalArgumentException("Word 表格行数超出处理上限");
            if (row.getCtRow().isSetTrPr() && (row.getCtRow().getTrPr().sizeOfGridBeforeArray() > 0
                    || row.getCtRow().getTrPr().sizeOfGridAfterArray() > 0)) reliable = false;
            StringBuilder text = new StringBuilder();
            int column = 0;
            List<RagStructuredTable.Cell> structuredCells = new ArrayList<RagStructuredTable.Cell>();
            for (XWPFTableCell cell : row.getTableCells()) {
                column++;
                if (column > 256) throw new IllegalArgumentException("Word 表格列数超出处理上限");
                if (!cell.getTables().isEmpty()) throw new IllegalArgumentException("Word 嵌套表格暂不支持自动解析");
                boolean cellReliable = true;
                if (cell.getCTTc().isSetTcPr() && (cell.getCTTc().getTcPr().isSetGridSpan()
                        || cell.getCTTc().getTcPr().isSetHMerge() || cell.getCTTc().getTcPr().isSetVMerge())) {
                    reliable = false;
                    cellReliable = false;
                }
                String value = cell.getText() == null ? "" : cell.getText();
                if (value.length() > 32767) throw new IllegalArgumentException("Word 表格单元格内容过长");
                if (value != null && !value.isBlank())
                    text.append("第").append(column).append("列：").append(value.trim()).append("\n");
                for (XWPFParagraph paragraph : cell.getParagraphs()) {
                    for (XWPFRun run : paragraph.getRuns()) {
                        if (run.getCTR().sizeOfObjectArray() > 0 || run.getCTR().sizeOfPictArray() > 0
                                || (run.getCTR().sizeOfDrawingArray() > 0 && run.getEmbeddedPictures().isEmpty())) {
                            reliable = false;
                            cellReliable = false;
                            addWarning(warnings, "Word 表格含未识别的图形或嵌入对象，不能进行精确统计。");
                        }
                        for (XWPFPicture picture : run.getEmbeddedPictures()) {
                            reliable = false;
                            cellReliable = false;
                            if (++images[0] > MAX_IMAGES) throw new IllegalArgumentException("Word 图片数量超过处理上限");
                            String recognized = recognizePicture(picture.getPictureData().getData(), folder, images[0]);
                            addWarning(warnings, "Word 表格中的图片使用本地 OCR，关键数字可能需要核对。");
                            if (!recognized.isBlank()) text.append("第").append(column).append("列图片：").append(recognized).append("\n");
                        }
                    }
                }
                if (sourceRow == 1) columns.add(new RagStructuredTable.Column(column, value, cellReliable));
                else structuredCells.add(new RagStructuredTable.Cell(column, value, cellReliable));
            }
            if (sourceRow == 1) width = column;
            else {
                if (column != width) rectangular = false;
                structuredRows.add(new RagStructuredTable.Row(sourceRow, List.copyOf(structuredCells)));
            }
            if (text.length() == 0) continue;
            if (rowIndex++ == 0) header = text.toString();
            String content = "表格表头：\n" + header + "表格行：\n" + text;
            addBlock(parts, content, "WORD_TABLE_ROW", ++order[0], true);
        }
        if (rowIndex == 0) throw new IllegalArgumentException("Word 表格没有可识别的内容");
        if (width < 1 || !rectangular) {
            addWarning(warnings, "Word 表格行列不规则，仅用于内容召回，不能进行精确统计。");
        } else {
            if (!reliable) addWarning(warnings, "Word 表格含合并单元格或图片，不能进行精确统计。");
            tables.add(new RagStructuredTable("Word 表格 " + (tables.size() + 1), tables.size(), 1,
                    List.copyOf(columns), List.copyOf(structuredRows), reliable));
        }
    }

    /**
     * 使用基础 Word 解析器读取 DOC 正文和图片，提示旧格式结构可能不完整。
     *
     * @param bytes DOC 文件字节
     * @return 分片和旧格式结构提示
     * @throws IOException 文档或 OCR 处理失败时抛出
     */
    private Result doc(byte[] bytes) throws IOException {
        if (bytes.length < 4 || (bytes[0] & 0xff) != 0xd0 || (bytes[1] & 0xff) != 0xcf)
            throw new IllegalArgumentException("文件内容与 DOC 格式不一致");
        Path folder = Files.createTempDirectory("aic4j-rag-word-");
        List<KnowledgeChunkDraft> parts = new ArrayList<KnowledgeChunkDraft>();
        List<String> warnings = new ArrayList<String>();
        warnings.add("DOC 采用基础结构解析，复杂表格和图片位置可能不完整。");
        int order = 0;
        int imageCount = 0;
        try (HWPFDocument document = new HWPFDocument(new ByteArrayInputStream(bytes));
                WordExtractor extractor = new WordExtractor(document)) {
            String text = extractor.getText();
            if (text.length() > MAX_CHARS) throw new IllegalArgumentException("Word 文字超过处理上限");
            for (String paragraph : text.split("\\r?\\n")) {
                if (!paragraph.isBlank()) addBlock(parts, paragraph.trim(), "PARAGRAPH", ++order, true);
            }
            for (Picture picture : document.getPicturesTable().getAllPictures()) {
                if (++imageCount > MAX_IMAGES) throw new IllegalArgumentException("Word 图片数量超过处理上限");
                String recognized = recognizePicture(picture.getContent(), folder, imageCount);
                if (!recognized.isBlank()) addBlock(parts, recognized, "OCR", ++order, true);
                else addWarning(warnings, "部分 Word 图片未识别到文字，图片内容可能无法检索。");
            }
        } finally {
            clean(folder);
        }
        if (parts.isEmpty()) throw new IllegalArgumentException("Word 文档没有可检索内容");
        return new Result(List.copyOf(parts), List.copyOf(warnings));
    }

    /**
     * 检查图片尺寸并调用本地 OCR；只使用当前文档独占的临时目录。
     *
     * @param bytes 图片字节
     * @param folder 当前文档的临时目录
     * @param sequence 当前图片序号
     * @return OCR 识别到的文字
     * @throws IOException 图片不支持、过大或识别失败时抛出
     */
    private String recognizePicture(byte[] bytes, Path folder, int sequence) throws IOException {
        BufferedImage image;
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) throw new IllegalArgumentException("图片无法读取");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IllegalArgumentException("图片格式暂不支持");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels < 1 || pixels > MAX_IMAGE_PIXELS) throw new IllegalArgumentException("图片尺寸超出限制");
                image = reader.read(0);
            } finally {
                reader.dispose();
            }
        }
        Path imageFolder = Files.createDirectory(folder.resolve("image-" + sequence));
        Path path = imageFolder.resolve("source.png");
        if (!ImageIO.write(image, "png", path.toFile())) throw new IOException("无法保存图片");
        return ocr.recognize(List.of(path), imageFolder).get(0).trim();
    }

    /**
     * 将一个内容块切成带来源顺序和完整条目的子片。
     *
     * @param parts 接收生成分片的列表
     * @param text 内容块原文
     * @param type 内容类型
     * @param order 内容在文档中的顺序
     * @param warning 是否需要质量提示
     */
    private void addBlock(List<KnowledgeChunkDraft> parts, String text, String type, int order, boolean warning) {
        if (text.length() > 1_000_000) throw new IllegalArgumentException("单个文档内容块过长");
        String title = "文档内容第" + order + "块";
        String key = "word_or_text_block_" + order;
        for (String piece : RagTextSplitter.split(text, MAX_PART)) {
            parts.add(new KnowledgeChunkDraft(piece, List.of(title), type, order, order,
                    key, title, text, List.of(), warning));
        }
    }

    /**
     * 添加去重后的质量提示。
     *
     * @param warnings 当前提示列表
     * @param message 待添加的提示
     */
    private void addWarning(List<String> warnings, String message) {
        if (!warnings.contains(message)) warnings.add(message);
    }

    /**
     * 删除当前处理过程创建的独立临时目录及内容。
     *
     * @param folder 当前文档的临时目录
     * @throws IOException 清理失败时抛出
     */
    private void clean(Path folder) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (java.util.stream.Stream<Path> entries = Files.walk(folder)) {
            Iterator<Path> iterator = entries.iterator();
            while (iterator.hasNext()) paths.add(iterator.next());
        }
        Collections.reverse(paths);
        for (Path path : paths) {
            if (!path.normalize().startsWith(folder.normalize())) throw new IOException("临时文件路径无效");
            Files.deleteIfExists(path);
        }
    }

    /** 文档解析结果：保存检索分片、去重提示以及可追溯的表格快照。 */
    public record Result(List<KnowledgeChunkDraft> chunks, List<String> warnings,
            List<RagStructuredTable> tables) {
        /**
         * 为无结构化表格的文档创建结果。
         *
         * @param chunks 文档分片
         * @param warnings 解析质量提示
         */
        public Result(List<KnowledgeChunkDraft> chunks, List<String> warnings) {
            this(chunks, warnings, List.of());
        }
    }
}
