package com.aic4j.service.impl.knowledge;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * 在一个 PDF 内统计正文字号、标题行与文字层异常。每次解析独占一份统计结果。
 * <p>字体能正常显示，并不保证复制出来的数字和标点正确。保留物理页和原始行，
 * 让 OCR 负责恢复印刷字符，字号只提供标题边界，不按照文件名、行业或词典决定分片。
 */
final class RagPdfLayout extends PDFTextStripper {
    private final List<Page> pages = new ArrayList<>();
    private final Map<Integer, Integer> sizes = new HashMap<>();
    private final Set<Integer> damaged = new HashSet<>();
    private final Set<Integer> columns = new HashSet<>();
    private final Map<String, Integer> follows = new HashMap<>();
    private int bodySize;
    private int characters;

    /** 每行只保留文字和占主导的字号，避免将整个 PDF 的字形对象留在堆内。 */
    private record Line(String text, int size, float end, float baseline) {}

    /** 页号由列表下标确定，页内位置遵循排版顺序。 */
    private static final class Page {
        final List<Line> lines = new ArrayList<>();
        final List<String> headings = new ArrayList<>();
        int han;
        int punctuation;
        int invalid;
        int digits;
        int fragments;
        int length;
    }

    /** 让 PDFBox 先按位置还原行，再收集标题，不改动 SDK 对双栏正文的排序。 */
    private RagPdfLayout() throws IOException {
        setSortByPosition(true);
    }

    /**
     * 读取文字层，并用整篇文档的主字号区分正文和醒目短标题。
     * @param document 已经校验过页数的文档
     * @return 限于当前文档的分析结果
     * @throws IOException 文字层读取失败
     */
    static RagPdfLayout inspect(PDDocument document) throws IOException {
        RagPdfLayout layout = new RagPdfLayout();
        // 无内容流的页不会触发 PDFBox 的 startPage 回调，先按真实页数占位，防止错页。
        for (int i = 0; i < document.getNumberOfPages(); i++) layout.pages.add(new Page());
        layout.writeText(document, Writer.nullWriter());
        layout.classify();
        return layout;
    }

    /**
     * 收集行内字形的显示字号，并单独统计中文正文缺少标点、字符不可用等信号。
     * @param text 当前行的文字层内容
     * @param positions PDFBox 提供的字形位置
     */
    @Override
    protected void writeString(String text, List<TextPosition> positions) {
        String value = text.strip();
        if (value.isEmpty() || positions.isEmpty()) return;
        characters += value.length();
        if (characters > 8_000_000) throw new IllegalArgumentException("PDF 文字层超出分析上限");
        Page page = pages.get(getCurrentPageNo() - 1);
        if (++page.fragments > 50000) throw new IllegalArgumentException("单页文字对象过多，无法安全分析版面");
        int size = Math.round(positions.get(positions.size() / 2).getFontSizeInPt());
        sizes.put(size, sizes.getOrDefault(size, 0) + value.length());
        TextPosition first = positions.get(0);
        TextPosition last = positions.get(positions.size() - 1);
        String joined = value;
        if (!page.lines.isEmpty()) {
            // 字距较大的标题可能被 PDFBox 拆成多个词，同行且字距合理时还原，禁止跨栏拼接。
            Line before = page.lines.get(page.lines.size() - 1);
            float gap = first.getXDirAdj() - before.end;
            if (before.size == size && Math.abs(before.baseline - first.getYDirAdj()) < 1.5
                    && gap >= -1 && gap <= size * 1.6 && before.text.length() + value.length() < 256) {
                page.lines.remove(page.lines.size() - 1);
                joined = before.text + value;
            }
        }
        page.lines.add(new Line(joined, size, last.getXDirAdj() + last.getWidthDirAdj(), first.getYDirAdj()));
        page.length += value.length();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) page.han++;
            if ("，。！？：；,.!?;:".indexOf(ch) >= 0) page.punctuation++;
            if (Character.isDigit(ch)) page.digits++;
            if (ch == '\ufffd' || Character.getType(ch) == Character.PRIVATE_USE) page.invalid++;
        }
    }

    /**
     * 用字数加权，防止一页的大标题覆盖其余页面的正文样式。
     * <p>长中文正文几乎完全没有标点时先标为可疑。仅当全书大量页面同样异常时，
     * 才把文字较少的同类页面一起交给 OCR，防止单个表格或目录触发全书识别。
     */
    private void classify() {
        for (int size : sizes.keySet()) {
            if (sizes.get(size) > sizes.getOrDefault(bodySize, 0)) bodySize = size;
        }
        Map<String, Integer> repeated = new HashMap<>();
        // 页眉页脚可能仍有正常的一至四位页码，不能据此判定整页文字可用。
        int abnormal = 0;
        for (Page page : pages) {
            if (suspiciousProse(page.han, page.punctuation, page.digits)) abnormal++;
            for (Line line : page.lines) {
                if (!prominent(line)) continue;
                String label = compact(line.text);
                repeated.put(label, repeated.getOrDefault(label, 0) + 1);
            }
        }
        boolean widespread = abnormal >= 3 && abnormal * 2 >= pages.size();
        for (int index = 0; index < pages.size(); index++) {
            Page page = pages.get(index);
            if ((page.invalid >= 3 && page.invalid * 20 >= page.length)
                    || (widespread && page.punctuation <= 1 && page.digits <= 4 && page.han > 0)) {
                damaged.add(index + 1);
            }
            for (Line line : page.lines) {
                // 高频页眉、固定栏名等不能作为不同条目的边界。
                if (prominent(line) && repeated.get(compact(line.text)) <= Math.max(2, pages.size() / 10))
                    page.headings.add(compact(line.text));
            }
        }
    }

    /**
     * 判断正文是否缺少通常应出现的标点和数字。只作为文档级异常的投票，单页不会触发全书 OCR。
     * @param han 页面汉字数量
     * @param punctuation 常见中英文标点数量
     * @param digits 包括页码在内的十进制数字数量
     * @return 页面是否具备文字映射异常的特征
     */
    static boolean suspiciousProse(int han, int punctuation, int digits) {
        return han >= 160 && punctuation == 0 && digits <= 4;
    }

    /** 只接受明显大于正文、含有效文字且没有句末标点的短行。 */
    private boolean prominent(Line line) {
        return bodySize > 0 && line.size >= bodySize * 1.25 && line.text.length() >= 2 && line.text.length() <= 72
                && line.text.matches(".*\\p{L}.*") && !line.text.matches(".*[。；，,;.]$");
    }

    /** 比较标题时忽略排版产生的字符间距，不直接删除正文里的空格。 */
    private static String compact(String text) {
        return java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC).replaceAll("[\\s　]+", "");
    }

    /**
     * 纯图片页使用整页坐标，正常混排页沿用独立图片和表格解析路径。
     * @param nodes SDK 按阅读顺序输出的顶层区域
     * @return 需要整页识别的物理页号
     */
    Set<Integer> ocrPages(com.fasterxml.jackson.databind.JsonNode nodes) {
        Set<Integer> selected = new HashSet<>(damaged);
        Map<Integer, com.fasterxml.jackson.databind.JsonNode> previous = new HashMap<>();
        for (var node : nodes) {
            int page = node.path("page number").asInt();
            if (page < 1 || page > pages.size()) continue;
            // 两个竖向范围重叠、横向留有间距的文字区域可能分属左右栏。保持 SDK 的块边界。
            var box = node.path("bounding box");
            if ("paragraph".equals(node.path("type").asText()) && box.size() == 4) {
                var left = previous.put(page, box);
                if (left != null && Math.min(left.get(3).asDouble(), box.get(3).asDouble())
                        - Math.max(left.get(1).asDouble(), box.get(1).asDouble()) > 4
                        && Math.max(left.get(0).asDouble(), box.get(0).asDouble())
                        - Math.min(left.get(2).asDouble(), box.get(2).asDouble()) > 8) columns.add(page);
            }
            if ("image".equals(node.path("type").asText()) && pages.get(page - 1).length == 0)
                selected.add(page);
        }
        return selected;
    }

    /** 双栏页面保留版面分析器提供的原始阅读区域，禁止跨栏或跨页混拼。 */
    boolean hasColumns(int page) { return columns.contains(page); }

    /** 返回该页经字号和重复频率筛选的标题候选。 */
    List<String> headings(int page) { return pages.get(page - 1).headings; }

    /**
     * 根据版面锚点学习本文件的重复条目样式。只统计标题后两行短字段同时出现的模式，
     * 用占位符表示可变数字。相同模式至少出现三次才可用于补全遗漏的标题。
     * @param page 物理页号
     * @param text 对应页的原始 OCR 文本
     */
    void observe(int page, String text) {
        List<String> lines = lines(text);
        for (int i = 0; i + 2 < lines.size(); i++) {
            if (!headings(page).contains(compact(lines.get(i)))) continue;
            String pair = signature(lines, i);
            if (!pair.isEmpty()) follows.put(pair, follows.getOrDefault(pair, 0) + 1);
        }
    }

    /** 仅归纳含数字、没有正文句末标点的两行短字段，普通散文不参与模板推断。 */
    private String signature(List<String> lines, int index) {
        if (index + 2 >= lines.size()) return "";
        StringBuilder pair = new StringBuilder();
        for (int i = index + 1; i <= index + 2; i++) {
            String value = compact(lines.get(i));
            if (value.length() < 2 || value.length() > 24 || !value.matches(".*\\p{N}.*")
                    || !value.matches(".*\\p{L}.*") || value.matches(".*[。；，,;！!].*")) return "";
            pair.append('|').append(value.replaceAll("\\p{N}+", "#"));
        }
        return pair.toString();
    }

    /** 仅去掉带装饰线的首尾页码，正文里的独立数字可能是编号或数量，必须保留。 */
    private List<String> lines(String text) {
        List<String> lines = new ArrayList<>();
        for (String raw : text.split("\\R")) if (!raw.isBlank()) lines.add(raw.strip());
        if (lines.size() > 1 && folio(lines.get(lines.size() - 1))) lines.remove(lines.size() - 1);
        if (lines.size() > 1 && folio(lines.get(0))) lines.remove(0);
        return lines;
    }

    /** 页码两端同时带横线才作为页边装饰处理。 */
    private boolean folio(String line) {
        return compact(line).matches("[-—–一]{1,3}\\d{1,5}[-—–一]{1,3}");
    }

    /**
     * 为当前页建立左右各两个汉字的定位索引。相同上下文出现多次时写入空标记，
     * 这样在对齐长文时既不需要反复查找整页，也不会随意选取其中一次出现的位置。
     * @param page 本次 OCR 的原始物理页
     * @return 上下文与可唯一定位的文字层汉字
     */
    private Map<String, Character> anchors(Page page) {
        Map<String, Character> result = new HashMap<>();
        if (page.length > 10000) return result;
        for (Line line : page.lines) {
            String text = line.text;
            for (int i = 2; i + 2 < text.length(); i++) {
                if (!hanWindow(text, i)) continue;
                String key = text.substring(i - 2, i) + text.substring(i + 1, i + 3);
                result.put(key, result.containsKey(key) ? (char) 0 : text.charAt(i));
            }
        }
        return result;
    }

    /** 只核对连续汉字，避免把乱码字体的符号覆盖到 OCR 的数字、单位边界或标点上。 */
    private boolean hanWindow(String value, int center) {
        for (int at = center - 2; at <= center + 2; at++)
            if (Character.UnicodeScript.of(value.charAt(at)) != Character.UnicodeScript.HAN) return false;
        return true;
    }

    /**
     * 仅纠正原文两侧均能连续对齐且唯一定位的单个近形字，原始 PDF 随版本保留。
     * @param anchors 同一页的文字位置索引
     * @param line 待核对的图像识别行
     * @return 保留原始行次序的文本
     */
    private String align(Map<String, Character> anchors, String line) {
        if (line.length() < 5 || anchors.isEmpty()) return line;
        StringBuilder value = new StringBuilder(line);
        for (int i = 2; i + 2 < line.length(); i++) {
            if (!hanWindow(line, i)) continue;
            String key = line.substring(i - 2, i) + line.substring(i + 1, i + 3);
            Character replacement = anchors.get(key);
            if (replacement != null && replacement != 0) value.setCharAt(i, replacement);
        }
        return value.toString();
    }

    /**
     * 优先匹配本页独立的大字号标题，再检查本书重复短字段和独立的双段式小标题。
     * @param page 物理页号
     * @param text OCR 识别文本
     * @return 按阅读顺序排列的段落和标题
     */
    List<Block> blocks(int page, String text) {
        List<Block> result = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        List<String> titles = new ArrayList<>(headings(page));
        Map<String, Character> anchors = anchors(pages.get(page - 1));
        List<String> lines = lines(text);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String label = compact(line);
            boolean template = label.length() >= 2 && label.length() <= 48
                    && !label.matches(".*[。；，,;！!].*") && follows.getOrDefault(signature(lines, i), 0) >= 3;
            boolean subtitle = label.matches("[\\p{L}]{2,14}[-—–]{2,4}[\\p{L}]{2,24}");
            boolean partialTitle = false;
            for (String candidate : titles) {
                if (candidate.length() >= 2 && label.length() <= candidate.length() + 3
                        && (label.startsWith(candidate) || label.endsWith(candidate))) partialTitle = true;
            }
            // 短标题中存在缺字占位符时，要求能定位到本页标题或已经学到的相邻字段样式。
            if (titles.remove(label) || template || subtitle || (partialTitle && !signature(lines, i).isEmpty())) {
                if (!body.isEmpty()) result.add(new Block(false, body.toString().strip()));
                body.setLength(0);
                result.add(new Block(true, line));
            } else {
                body.append(align(anchors, line)).append('\n');
            }
        }
        if (!body.isEmpty()) result.add(new Block(false, body.toString().strip()));
        return result;
    }

    /** 标题标记与原文同时传递，避免将正文中的 Markdown 井号误判为标题。 */
    record Block(boolean heading, String text) {}
}
