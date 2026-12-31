package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.awt.image.BufferedImage;
import java.io.IOException;
import com.aic4j.model.RagStructuredTable;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 通过独立类加载器调用本地 PDF SDK，并将图片区域交给隔离 OCR 工作进程。
 *
 * <p>普通文字按 SDK 阅读顺序处理；图片和表格携带质量提示。仅为布局可信、表头清晰的
 * 矩形表开放原文等值统计。无法确认的关联保留来源，不能合并成精确结果。
 */
@Component
public class RagPdfParser {
    private static final String SDK_SHA256 = "B0D2D47E25996462DA7EA442250618A2AC90EAF6A97ED908B16685CFBF5C2A04";
    private static final int MAX_PAGES = 500;
    private static final int MAX_IMAGES = 30;
    private static final int MAX_PART = 500;
    private static final double DPI = 150.0;
    private static final double MAX_PAGE_PIXELS = 20_000_000;
    private final String sdkJar;
    private final ObjectMapper json;
    private final RagLocalOcr ocr;
    private URLClassLoader loader;

    /**
     * 配置本地 PDF SDK 路径、JSON 解析器和隔离 OCR 执行器。
     *
     * @param sdkJar 固定版本的本地 PDF SDK JAR 路径
     * @param json 项目的 JSON 解析器
     * @param ocr 独立工作进程中的本地 OCR 模型
     */
    public RagPdfParser(@Value("${app.rag.pdf-sdk-jar:./data/rag-sdk/opendataloader-pdf-cli-2.6.0.jar}")
            String sdkJar, ObjectMapper json, RagLocalOcr ocr) {
        this.sdkJar = sdkJar;
        this.json = json;
        this.ocr = ocr;
    }

    /**
     * 为兼容调用方返回 PDF 的检索分片；需要质量提示时请使用 parse。
     *
     * @param bytes 已通过大小和格式检查的 PDF 文件
     * @return 按阅读顺序排列的分片
     * @throws IOException 文件、SDK 或 OCR 处理失败时抛出
     */
    public List<KnowledgeChunkDraft> split(byte[] bytes) throws IOException {
        return parse(bytes).chunks();
    }

    /**
     * 根据原文阅读顺序解析 PDF，并记录 OCR、表格及未能确认的内容提示。
     *
     * @param bytes 已通过大小和格式检查的 PDF 文件
     * @return 包含分片和质量提示的解析结果
     * @throws IOException 文件、SDK、图片渲染或 OCR 处理失败时抛出
     */
    public synchronized PdfResult parse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P'
                || bytes[2] != 'D' || bytes[3] != 'F' || bytes[4] != '-')
            throw new IllegalArgumentException("文件内容与 PDF 格式不一致");
        Path folder = Files.createTempDirectory("aic4j-rag-pdf-").toRealPath(LinkOption.NOFOLLOW_LINKS);
        Path input = folder.resolve("source.pdf");
        try {
            Files.write(input, bytes, StandardOpenOption.CREATE_NEW);
            Path output = folder.resolve("output");
            Files.createDirectory(output);
            // 在交给版面 SDK 前检查页数，避免超大文档完成昂贵的推断后才被拒绝。
            try (PDDocument checked = PDDocument.load(bytes)) {
                if (checked.getNumberOfPages() < 1 || checked.getNumberOfPages() > MAX_PAGES)
                    throw new IllegalArgumentException("PDF 页数超出允许范围");
            }
            invokeSdk(input, output);
            Path resultPath = output.resolve("source.json");
            if (!Files.isRegularFile(resultPath, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("PDF 解析 SDK 没有返回结构化结果");
            if (Files.size(resultPath) > 64L * 1024 * 1024) throw new IllegalArgumentException("PDF 版面输出超出限制");
            JsonNode root = json.readTree(resultPath.toFile());
            int pages = root.path("number of pages").asInt();
            if (pages < 1 || pages > MAX_PAGES) throw new IllegalArgumentException("PDF 页数超出允许范围");
            List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
            List<String> warnings = new ArrayList<String>();
            List<RagStructuredTable> tables = new ArrayList<RagStructuredTable>();
            RagHeadingPath headings = new RagHeadingPath();
            boolean[] covered = new boolean[pages + 1];
            int[] order = new int[] {0};
            int[] imageCount = new int[] {0};
            try (PDDocument document = PDDocument.load(bytes)) {
                if (document.getNumberOfPages() != pages) throw new IllegalArgumentException("PDF 页数校验不一致");
                RagPdfLayout layout = RagPdfLayout.inspect(document);
                // 无效文字层不能同时作为结构化数据源。整页识别一次，避免对同一页面内的装饰图重复 OCR。
                java.util.Set<Integer> raster = layout.ocrPages(root.path("kids"));
                collect(root.path("kids"), pages, covered, order, imageCount, result, warnings, document, folder,
                        tables, headings, raster);
                // 对版面 SDK 识别成列表或文本段的对齐表格补做坐标检查，保留原有段落作为来源。
                if (raster.size() < pages) addBorderless(document, result, tables, warnings, covered, order, raster);
                collectForm(document, result, order, warnings);
                recognizeMissing(document, folder, layout, raster, covered, order, result, warnings);
                // 补识别的页面和表单按原始物理页归位，同一页保持版面 SDK 的阅读顺序。
                result.sort(new java.util.Comparator<KnowledgeChunkDraft>() {
                    public int compare(KnowledgeChunkDraft left, KnowledgeChunkDraft right) {
                        return Integer.compare(left.sourcePages().get(0), right.sourcePages().get(0));
                    }
                });
                result = RagPdfUnits.assemble(result, layout);
            }
            if (result.isEmpty()) throw new IllegalArgumentException("PDF 没有可检索文字");
            return new PdfResult(List.copyOf(result), List.copyOf(warnings), List.copyOf(tables));
        } finally {
            cleanOwnDirectory(folder);
        }
    }

    /**
     * 惰性加载并校验固定版本 SDK，通过隔离类加载器调用其 Java API 输出结构化 JSON。
     *
     * @param input 当前任务创建的 PDF 文件路径
     * @param output 当前任务创建的输出目录
     * @throws IOException SDK 不存在、校验失败或调用失败时抛出
     */
    private void invokeSdk(Path input, Path output) throws IOException {
        try {
            if (loader == null) {
                Path jar = Path.of(sdkJar).toAbsolutePath().normalize();
                if (!Files.isRegularFile(jar)) throw new IOException("本地 PDF 解析 SDK 尚未安装");
                if (!SDK_SHA256.equals(fileDigest(jar))) throw new IOException("本地 PDF 解析 SDK 校验失败");
                loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
            }
            Class<?> configType = Class.forName("org.opendataloader.pdf.api.Config", true, loader);
            Object config = configType.getConstructor().newInstance();
            configType.getMethod("setOutputFolder", String.class).invoke(config, output.toString());
            configType.getMethod("setGenerateJSON", boolean.class).invoke(config, true);
            configType.getMethod("setReadingOrder", String.class).invoke(config, "xycut");
            configType.getMethod("setImageOutput", String.class).invoke(config, "off");
            Class<?> sdk = Class.forName("org.opendataloader.pdf.api.OpenDataLoaderPDF", true, loader);
            ClassLoader original = Thread.currentThread().getContextClassLoader();
            java.util.logging.Logger sdkLogger = java.util.logging.Logger.getLogger("org.opendataloader.pdf");
            java.util.logging.Level previous = sdkLogger.getLevel();
            try {
                // SDK 默认会记录文档作者和标题；解析期间屏蔽该命名空间的信息级日志。
                sdkLogger.setLevel(java.util.logging.Level.WARNING);
                Thread.currentThread().setContextClassLoader(loader);
                sdk.getMethod("processFile", String.class, configType).invoke(null, input.toString(), config);
            } finally {
                Thread.currentThread().setContextClassLoader(original);
                sdkLogger.setLevel(previous);
            }
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("本地 PDF 解析失败", error);
        }
    }

    /**
     * 按 SDK 提供的阅读顺序遍历节点，分别处理文字、表格和图片区域。
     *
     * @param tables 当前文件已识别的表格快照
     * @param headings 按阅读顺序维护的标题层级
     * @param nodes 当前层级的结构节点
     * @param pages 原始 PDF 总页数
     * @param covered 每页是否发现可检索内容
     * @param order 全局来源块序号
     * @param imageCount 已处理的图片数
     * @param result 接收生成分片的列表
     * @param warnings 接收质量提示的列表
     * @param document 当前 PDFBox 文档
     * @param folder 当前任务独占的临时目录
     * @throws IOException 图片渲染或 OCR 失败时抛出
     */
    private void collect(JsonNode nodes, int pages, boolean[] covered, int[] order, int[] imageCount,
            List<KnowledgeChunkDraft> result, List<String> warnings, PDDocument document, Path folder,
            List<RagStructuredTable> tables, RagHeadingPath headings, java.util.Set<Integer> raster) throws IOException {
        if (!nodes.isArray()) return;
        for (JsonNode node : nodes) {
            String type = node.path("type").asText("");
            int page = node.path("page number").asInt();
            if (page < 1 || page > pages) throw new IllegalArgumentException("PDF 内容缺少可信页码");
            if (raster.contains(page)) continue;
            int before = result.size();
            if ("image".equals(type)) {
                if (++imageCount[0] > MAX_IMAGES) throw new IllegalArgumentException("PDF 图片区域数量超过允许上限");
                String recognized = recognizeImage(node, page, imageCount[0], document, folder);
                addWarning(warnings, "PDF 包含 OCR 识别内容，请结合原文核对关键数字。");
                if (!recognized.isBlank()) {
                    covered[page] = true;
                    addBlock(recognized, "OCR", page, ++order[0], true, result);
                    headings.attach(result, before);
                } else addWarning(warnings, "部分图片区域未识别到文字，图片内容可能无法检索。");
                continue;
            }
            if ("table".equals(type)) {
                addTable(node, page, order, result, tables, warnings, document, folder, imageCount);
                headings.attach(result, before);
                covered[page] = true;
                continue;
            }
            String content = node.path("content").asText("").trim();
            if (!content.isEmpty()) {
                covered[page] = true;
                if ("heading".equals(type) || "title".equals(type))
                    headings.update(node.path("heading level").asInt(node.path("level").asInt(1)), content);
                addBlock(content, type, page, ++order[0], false, result);
                headings.attach(result, before);
            } else {
                collect(node.path("kids"), pages, covered, order, imageCount, result, warnings, document, folder, tables, headings, raster);
                collect(node.path("list items"), pages, covered, order, imageCount, result, warnings, document, folder, tables, headings, raster);
            }
        }
    }

    /**
     * 把 PDF 表格的原始页、行列与跨度写入语义证据。只有列坐标连续、表头明确、无跨页、
     * 无单元格合并和图片的矩形表格可以作为原值查询快照，数字仍按文字保存。
     *
     * @param table SDK 返回的表格
     * @param page 所在物理页
     * @param order 文档块序号
     * @param result 原文分片
     * @param tables 独立表格快照集合
     * @param warnings 不确定结构和跨页提示
     * @param document 用于图片识别的原文件
     * @param folder 本任务独占临时目录
     * @param imageCount 文件内已使用的图片识别配额
     * @throws IOException 单元格图片识别失败时中止
     */
    private void addTable(JsonNode table, int page, int[] order, List<KnowledgeChunkDraft> result,
            List<RagStructuredTable> tables, List<String> warnings, PDDocument document, Path folder,
            int[] imageCount) throws IOException {
        JsonNode rows = table.path("rows");
        int width = table.path("number of columns").asInt();
        if (!rows.isArray() || rows.isEmpty() || width > 256 || rows.size() > 100000)
            throw new IllegalArgumentException("PDF 表格行列数量异常");
        boolean linked = table.hasNonNull("previous table id") || table.hasNonNull("next table id");
        boolean rectangular = width > 0 && table.path("number of rows").asInt() == rows.size();
        boolean trusted = !linked && rows.size() > 1;
        List<RagStructuredTable.Column> fields = new ArrayList<RagStructuredTable.Column>();
        List<RagStructuredTable.Row> records = new ArrayList<RagStructuredTable.Row>();
        String header = "";
        int rowIndex = 0;
        for (JsonNode row : rows) {
            rowIndex++;
            JsonNode cells = row.path("cells");
            if (!cells.isArray()) throw new IllegalArgumentException("PDF 表格行缺少单元格");
            rectangular &= row.path("row number").asInt() == rowIndex && cells.size() == width;
            List<RagStructuredTable.Cell> values = new ArrayList<RagStructuredTable.Cell>();
            StringBuilder text = new StringBuilder();
            for (JsonNode cell : cells) {
                int column = cell.path("column number").asInt();
                int rowSpan = cell.path("row span").asInt(1);
                int colSpan = cell.path("column span").asInt(1);
                if (column < 1) throw new IllegalArgumentException("PDF 表格缺少列位置");
                rectangular &= column == values.size() + 1 && rowSpan == 1 && colSpan == 1
                        && cell.path("row number").asInt() == rowIndex && cell.path("page number").asInt() == page;
                String value = nestedText(cell.path("kids"));
                if (containsImage(cell)) {
                    trusted = false;
                    if (++imageCount[0] > MAX_IMAGES) throw new IllegalArgumentException("图片数量超出限制");
                    String ocrText = recognizeImage(cell, page, imageCount[0], document, folder);
                    if (ocrText.isBlank()) addWarning(warnings, "表格内存在未识别的图片，已禁用精确统计。");
                    else if (value.isBlank()) value = ocrText;
                    else value = value + "（单元格区域 OCR，可能含重复文字：" + ocrText + "）";
                }
                if (rowIndex == 1) {
                    boolean headerCell = cell.path("is_header").asBoolean() && !value.isBlank();
                    trusted &= headerCell;
                    fields.add(new RagStructuredTable.Column(column, value, headerCell));
                } else if (cell.path("is_header").asBoolean()) trusted = false;
                values.add(new RagStructuredTable.Cell(column, value, true));
                text.append("第").append(column).append("列");
                if (rowSpan > 1 || colSpan > 1) text.append("（跨").append(rowSpan).append("行").append(colSpan).append("列）");
                text.append("：").append(value).append("\n");
            }
            if (rowIndex == 1) header = text.toString();
            else records.add(new RagStructuredTable.Row(rowIndex, List.copyOf(values)));
            if (text.length() == 0) throw new IllegalArgumentException("PDF 表格行结构无法识别");
            String full = "第" + page + "页，表格第" + rowIndex + "行\n表头候选：\n" + header + "原始行：\n" + text;
            if (full.length() > 100000) throw new IllegalArgumentException("PDF 表格行内容过长");
            addBlock(full, "PDF_TABLE_ROW", page, ++order[0], true, result);
        }
        if (rectangular) {
            int ordinal = tables.size();
            tables.add(new RagStructuredTable("第" + page + "页 · 表" + (ordinal + 1), ordinal, 1,
                    List.copyOf(fields), List.copyOf(records), trusted));
        }
        if (linked) addWarning(warnings, "疑似跨页表格已按页保留，未自动拼接，禁用整表统计。");
        else if (!rectangular || !trusted) addWarning(warnings, "表格有合并、图片或不确定的表头，已保留来源，禁用精确统计。");
        else addWarning(warnings, "PDF 表格仅支持对解析快照的原值查询，数值保留为文本。");
    }

    /**
     * 无已识别内容或图片坐标因页面旋转不可信时进行整页 OCR。
     *
     * @param page 物理页码
     * @param sequence 本文件的识别序号
     * @param document 已打开的 PDF
     * @param folder 独占临时目录
     * @return 识别文本
     * @throws IOException 渲染或识别失败
     */
    private String recognizePage(int page, int sequence, PDDocument document, Path folder) throws IOException {
        PDRectangle crop = document.getPage(page - 1).getCropBox();
        if (crop.getWidth() * crop.getHeight() * DPI * DPI / (72.0 * 72.0) > MAX_PAGE_PIXELS)
            throw new IllegalArgumentException("PDF 页面尺寸超过识别上限");
        Path dir = Files.createDirectory(folder.resolve("page-" + sequence));
        Path image = dir.resolve("source.png");
        BufferedImage rendered = new PDFRenderer(document).renderImageWithDPI(page - 1, (float) DPI);
        if (!ImageIO.write(rendered, "png", image.toFile())) throw new IOException("PDF 页面渲染失败");
        return ocr.recognize(List.of(image), dir).get(0).trim();
    }

    /**
     * 每批最多渲染十个物理页。按页检查像素和整本文档的累计开销，限制临时磁盘占用。
     * <p>低质量文字层页面不参与精确表格统计。无法识别的页面阻止发布，保留原版本。
     * @param document 当前打开的 PDF
     * @param folder 本次解析独占目录
     * @param layout 文字层版面信息
     * @param raster 已判定需整页识别的页码
     * @param covered 已成功处理的页面
     * @param order 当前物理块编号
     * @param result 按页追溯的解析结果
     * @param warnings 去重后的质量提示
     */
    private void recognizeMissing(PDDocument document, Path folder, RagPdfLayout layout,
            java.util.Set<Integer> raster, boolean[] covered, int[] order,
            List<KnowledgeChunkDraft> result, List<String> warnings) throws IOException {
        List<Integer> pending = new ArrayList<>();
        double totalPixels = 0;
        for (int page = 1; page < covered.length; page++) {
            if (covered[page] && !raster.contains(page)) continue;
            PDRectangle crop = document.getPage(page - 1).getCropBox();
            double pixels = crop.getWidth() * crop.getHeight() * DPI * DPI / (72.0 * 72.0);
            totalPixels += pixels;
            if (!(pixels > 0 && pixels <= MAX_PAGE_PIXELS) || totalPixels > 1_200_000_000L)
                throw new IllegalArgumentException("PDF 页面累计识别开销超过上限，请分卷上传");
            pending.add(page);
        }
        if (pending.isEmpty()) return;
        addWarning(warnings, "部分页面无可用文字层或字符编码异常，已整页 OCR。数字与罕见字可能有误，识别区域不参与精确统计。");
        PDFRenderer renderer = new PDFRenderer(document);
        List<String> recognized = new ArrayList<>();
        long characters = 0;
        for (int start = 0; start < pending.size(); start += 10) {
            Path dir = Files.createDirectory(folder.resolve("pages-" + start));
            try {
                List<Path> images = new ArrayList<>();
                for (int index = start; index < Math.min(start + 10, pending.size()); index++) {
                    int page = pending.get(index);
                    Path image = dir.resolve(page + ".png");
                    BufferedImage rendered = renderer.renderImageWithDPI(page - 1, (float) DPI);
                    if (!ImageIO.write(rendered, "png", image.toFile())) throw new IOException("PDF 页面渲染失败");
                    images.add(image);
                }
                List<String> texts = ocr.recognize(images, dir);
                for (int i = 0; i < texts.size(); i++) {
                    int page = pending.get(start + i);
                    if (texts.get(i).isBlank()) throw new IllegalArgumentException("PDF 第" + page + "页无法识别，未切换发布版本");
                    characters += texts.get(i).length();
                    if (characters > 8_000_000) throw new IllegalArgumentException("PDF 识别文字超过分析上限");
                    layout.observe(page, texts.get(i));
                    recognized.add(texts.get(i));
                }
            } finally {
                cleanOwnDirectory(dir);
            }
        }
        // 先统计全书，再切回每一页。第一批和最后一批使用相同的版式证据。
        for (int i = 0; i < pending.size(); i++) {
            int page = pending.get(i);
            for (RagPdfLayout.Block block : layout.blocks(page, recognized.get(i))) {
                addBlock(block.text(), block.heading() ? "OCR_HEADING" : "OCR_BODY",
                        page, ++order[0], true, result);
            }
        }
    }

    /**
     * 按坐标恢复无边框表格，并保持语义分片与结构快照的行列顺序一致。
     * <p>重复表头可能是跨页续表，无法判断时保留各页，不用其中一页代表整表。
     *
     * @param document 原生 PDF
     * @param result 现有分片，追加带字段名、物理页和基线范围的行片段
     * @param tables 文档内所有表的快照
     * @param warnings 文件质量提示
     * @param covered 已有可检索内容的页码
     * @param order 文档中唯一的块序号
     */
    private void addBorderless(PDDocument document, List<KnowledgeChunkDraft> result, List<RagStructuredTable> tables,
            List<String> warnings, boolean[] covered, int[] order, java.util.Set<Integer> raster) throws IOException {
        var nativeTables = new java.util.HashSet<Integer>(raster);
        for (var part : result) {
            if ("PDF_TABLE_ROW".equals(part.chunkType())) nativeTables.addAll(part.sourcePages());
        }
        var areas = RagBorderlessReader.read(document, nativeTables, warnings);
        var occurrences = new java.util.HashMap<List<String>, Integer>();
        for (var area : areas) occurrences.put(area.labels(), occurrences.getOrDefault(area.labels(), 0) + 1);
        for (var area : areas) {
            boolean trusted = area.certain() && occurrences.get(area.labels()) == 1;
            int ordinal = tables.size();
            String label = "第" + area.page() + "页 · 无边框表" + (ordinal + 1);
            List<RagStructuredTable.Column> cols = new ArrayList<>();
            for (int c = 0; c < area.labels().size(); c++)
                cols.add(new RagStructuredTable.Column(c + 1, area.labels().get(c), trusted));
            List<RagStructuredTable.Row> rows = new ArrayList<>();
            int sourceRow = 1;
            for (List<String> row : area.rows()) {
                var values = new ArrayList<RagStructuredTable.Cell>();
                StringBuilder text = new StringBuilder(label).append("，第").append(++sourceRow).append("行")
                        .append("，表区基线 ").append(area.top()).append("–").append(area.bottom()).append(" pt\n");
                for (int c = 0; c < row.size(); c++) {
                    values.add(new RagStructuredTable.Cell(c + 1, row.get(c), trusted));
                    text.append(area.labels().get(c)).append("（第").append(c + 1).append("列）：")
                            .append(row.get(c).isEmpty() ? "〔未识别到值〕" : row.get(c)).append('\n');
                }
                rows.add(new RagStructuredTable.Row(sourceRow, values));
                addBlock(text.toString(), "PDF_BORDERLESS_ROW", area.page(), ++order[0], !trusted, result);
            }
            tables.add(new RagStructuredTable(label, ordinal, 1, cols, rows, trusted));
            covered[area.page()] = true;
            addWarning(warnings, trusted ? "无边框表已按坐标恢复，仅支持对当前文字快照查询。"
                    : "无边框表可能存在跨页、缺值或折行，已按页保留字段位置，禁用精确统计。");
        }
    }

    /** 只读取带真实页码的普通表单字段，跳过密码、签名和未知位置，绝不调用脚本。 */
    private void collectForm(PDDocument document, List<KnowledgeChunkDraft> result,
            int[] order, List<String> warnings) throws IOException {
        var form = document.getDocumentCatalog().getAcroForm();
        if (form == null) return;
        for (var field : form.getFieldTree()) {
            if (!(field instanceof org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField)) continue;
            if (field instanceof org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField
                    || (field instanceof org.apache.pdfbox.pdmodel.interactive.form.PDTextField
                    && ((org.apache.pdfbox.pdmodel.interactive.form.PDTextField) field).isPassword())) continue;
            if (field.getWidgets().isEmpty() || field.getWidgets().get(0).getPage() == null) {
                addWarning(warnings, "表单中有缺少来源页的字段，未推断字段与值的关系。");
                continue;
            }
            int page = document.getPages().indexOf(field.getWidgets().get(0).getPage()) + 1;
            if (page < 1 || field.getValueAsString().isBlank()) continue;
            String label = field.getAlternateFieldName();
            if (label == null || label.isBlank()) label = field.getFullyQualifiedName();
            if (label != null && !label.isBlank()) addBlock(label + "：" + field.getValueAsString(),
                    "FORM_FIELD", page, ++order[0], false, result);
        }
    }

    /**
     * 递归检查表格节点中是否有图片，防止正文节点同时包含文字和图片时漏检。
     *
     * @param node PDF SDK 的结构节点或容器
     * @return 任意子节点是图片时返回 true
     */
    private boolean containsImage(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return false;
        if (node.isObject() && "image".equals(node.path("type").asText(""))) return true;
        java.util.Iterator<JsonNode> children = node.elements();
        while (children.hasNext()) if (containsImage(children.next())) return true;
        return false;
    }

    /**
     * 从表格单元格的子节点中提取文字，保留原来的顺序。
     *
     * @param nodes 单元格子节点数组
     * @return 拼接后的原始文字
     */
    private String nestedText(JsonNode nodes) {
        StringBuilder result = new StringBuilder();
        if (!nodes.isArray()) return "";
        for (JsonNode node : nodes) {
            // 这里只提取文字层。addTable 会按整个单元格的区域识别图片，同时禁用精确统计。
            if ("image".equals(node.path("type").asText(""))) continue;
            String text = node.path("content").asText("").trim();
            if (!text.isEmpty()) {
                if (result.length() > 0) result.append(' ');
                result.append(text);
            } else {
                String nested = nestedText(node.path("kids"));
                if (!nested.isBlank()) {
                    if (result.length() > 0) result.append(' ');
                    result.append(nested);
                }
            }
        }
        return result.toString();
    }

    /**
     * 渲染当前页面并按 SDK 的 PDF 坐标裁剪图片区域，再交给独立 OCR 进程。
     *
     * @param node 当前图片节点，包含 PDF 坐标
     * @param page 图片所在物理页码
     * @param sequence 当前图片序号
     * @param document 已打开的 PDF 文档
     * @param folder 当前任务独占目录
     * @return OCR 返回的文字；空字符串表示没有识别到文字
     * @throws IOException 页面渲染或 OCR 失败时抛出
     */
    private String recognizeImage(JsonNode node, int page, int sequence, PDDocument document, Path folder)
            throws IOException {
        JsonNode box = node.path("bounding box");
        if (!box.isArray() || box.size() != 4) throw new IllegalArgumentException("PDF 图片缺少可信坐标");
        PDPage sourcePage = document.getPage(page - 1);
        int rotation = ((sourcePage.getRotation() % 360) + 360) % 360;
        if (rotation != 0) return recognizePage(page, sequence, document, folder);
        PDRectangle crop = sourcePage.getCropBox();
        double expectedPixels = crop.getWidth() * crop.getHeight() * DPI * DPI / (72.0 * 72.0);
        if (expectedPixels > MAX_PAGE_PIXELS) throw new IllegalArgumentException("PDF 页面尺寸超过识别上限");
        BufferedImage rendered = new PDFRenderer(document).renderImageWithDPI(page - 1, (float) DPI);
        double xScale = rendered.getWidth() / (double) crop.getWidth();
        double yScale = rendered.getHeight() / (double) crop.getHeight();
        int left = Math.max(0, (int) Math.floor((box.get(0).asDouble() - crop.getLowerLeftX()) * xScale));
        int right = Math.min(rendered.getWidth(),
                (int) Math.ceil((box.get(2).asDouble() - crop.getLowerLeftX()) * xScale));
        int top = Math.max(0, (int) Math.floor((crop.getUpperRightY() - box.get(3).asDouble()) * yScale));
        int bottom = Math.min(rendered.getHeight(),
                (int) Math.ceil((crop.getUpperRightY() - box.get(1).asDouble()) * yScale));
        if (right <= left || bottom <= top) throw new IllegalArgumentException("PDF 图片坐标无效");
        Path imageFolder = Files.createDirectory(folder.resolve("image-" + sequence));
        Path image = imageFolder.resolve("source.png");
        if (!ImageIO.write(rendered.getSubimage(left, top, right - left, bottom - top), "png", image.toFile()))
            throw new IOException("无法保存 PDF 图片区域");
        return ocr.recognize(List.of(image), imageFolder).get(0).trim();
    }

    /**
     * 将一块内容按长度拆成子片，保留页码、来源顺序和质量状态。
     *
     * @param text 内容块原文
     * @param type 内容类型
     * @param page 来源物理页码
     * @param block 来源块序号
     * @param warning 内容是否需要质量提示
     * @param result 接收分片的列表
     */
    private void addBlock(String text, String type, int page, int block, boolean warning,
            List<KnowledgeChunkDraft> result) {
        String content = text.trim();
        if (content.length() > 1_000_000) throw new IllegalArgumentException("PDF 内容块过长");
        String title = "第" + page + "页 / 第" + block + "块";
        String key = "pdf_page_" + page + "_block_" + block;
        for (String piece : RagTextSplitter.split(content, MAX_PART)) {
            result.add(new KnowledgeChunkDraft(piece,
                    List.of("第" + page + "页"), type, block, block,
                    key, title, content, List.of(page), warning));
        }
    }

    /**
     * 添加去重后的文档质量提示。
     *
     * @param warnings 当前提示列表
     * @param message 新提示
     */
    private void addWarning(List<String> warnings, String message) {
        if (!warnings.contains(message)) warnings.add(message);
    }

    /**
     * 计算本地 SDK 文件指纹，以确认使用的是固定版本发布包。
     *
     * @param path 本地 JAR 路径
     * @return 大写十六进制校验值
     * @throws IOException 文件读取或校验失败时抛出
     */
    private String fileDigest(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) >= 0) if (count > 0) digest.update(buffer, 0, count);
            return java.util.HexFormat.of().withUpperCase().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IOException("无法校验本地 SDK", error);
        }
    }

    /**
     * 只删除当前调用创建的独立临时目录及其中的文件。
     *
     * @param folder 当前任务独占的临时目录
     * @throws IOException 清理失败时抛出
     */
    private void cleanOwnDirectory(Path folder) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (java.util.stream.Stream<Path> entries = Files.walk(folder)) {
            java.util.Iterator<Path> iterator = entries.iterator();
            while (iterator.hasNext()) paths.add(iterator.next());
        }
        Collections.reverse(paths);
        for (Path path : paths) {
            if (!path.normalize().startsWith(folder)) throw new IOException("临时文件路径无效");
            Files.deleteIfExists(path);
        }
    }

    /** 服务关闭时释放 SDK 的线程池与独立类加载器。 */
    @PreDestroy
    public synchronized void close() {
        if (loader == null) return;
        try {
            Class<?> sdk = Class.forName("org.opendataloader.pdf.api.OpenDataLoaderPDF", true, loader);
            sdk.getMethod("shutdown").invoke(null);
            loader.close();
        } catch (Exception ignored) {
            // 关闭阶段无需覆盖其他处理结果。
        } finally {
            loader = null;
        }
    }

    /** PDF 解析结果：包含按阅读顺序生成的分片及去重后的质量提示。 */
    public record PdfResult(List<KnowledgeChunkDraft> chunks, List<String> warnings, List<RagStructuredTable> tables) {}
}
