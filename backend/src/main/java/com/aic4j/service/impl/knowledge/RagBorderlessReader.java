package com.aic4j.service.impl.knowledge;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * 解析 SDK 未识别成表格的原生 PDF 文字层。以字形基线和横向空隙寻找稳定列，
 * 保留单元格折行和缺值的证据。仅凭两列对齐不能区分正文与表格，因此不猜测双栏正文。
 * <p>按页清空字形，结果只包含通过连续多行验证的区域，保留原文页码和坐标。
 */
final class RagBorderlessReader extends PDFTextStripper {
    /** 表头及数据的物理页、纵向区域、表头和完整性标记。 */
    record Area(int page, int top, int bottom, List<String> labels,
                List<List<String>> rows, boolean certain) {}
    /** 同一基线内由一段连续字形组成的文本。 */
    private record Span(float x, float end, String text, boolean bold) {}
    /** 基线坐标自旋转校正后的页面上缘起算。 */
    private record Line(float y, List<Span> cells) {}
    private final List<TextPosition> glyphs = new ArrayList<>();
    private final List<Area> regions = new ArrayList<>();
    private final Set<Integer> nativeTables;
    private boolean overflow;
    private int glyphCount;

    /** 只在 SDK 没有给出原生表格的页面补识别，避免同一张表重复入库。 */
    private RagBorderlessReader(Set<Integer> nativeTables) throws IOException {
        this.nativeTables = nativeTables;
    }

    /**
     * 遍历 PDF 文字层。超出坐标安全预算时保留原版面解析结果，不出具猜测的统计。
     *
     * @param document 尚未关闭的本地 PDF
     * @param nativeTables 已由 SDK 解析表格的页码
     * @param warnings 对运营展示的文件级提示
     * @return 按物理页和纵向位置排列的表格区域
     */
    static List<Area> read(PDDocument document, Set<Integer> nativeTables, List<String> warnings) throws IOException {
        var reader = new RagBorderlessReader(nativeTables);
        reader.writeText(document, Writer.nullWriter());
        if (reader.overflow) warnings.add("部分页面文字坐标过密，已保留基础版面结果，未猜测表格。");
        return reader.regions;
    }

    /** 只收集当前页的水平方向非空字形，避免整份文档同时积累位置对象。 */
    @Override
    protected void processTextPosition(TextPosition position) {
        if (nativeTables.contains(getCurrentPageNo()) || position.getDir() != 0
                || position.getUnicode() == null || position.getUnicode().isBlank()) return;
        if (++glyphCount > 2_000_000 || glyphs.size() >= 50000) {
            overflow = true;
            return;
        }
        glyphs.add(position);
    }

    /** 结束一页后先按基线归行，再按 x 坐标拆列。达到预算的页不能使用残缺前缀。 */
    @Override
    protected void endPage(PDPage page) throws IOException {
        if (glyphs.size() >= 9 && glyphs.size() < 50000 && glyphCount <= 2_000_000) {
            glyphs.sort(new Comparator<TextPosition>() {
                public int compare(TextPosition a, TextPosition b) {
                    return Float.compare(a.getYDirAdj(), b.getYDirAdj());
                }
            });
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < glyphs.size();) {
                float y = glyphs.get(i).getYDirAdj();
                int last = i + 1;
                while (last < glyphs.size() && glyphs.get(last).getYDirAdj() - y <= 2.5f) last++;
                lines.add(new Line(y, spans(glyphs.subList(i, last))));
                i = last;
            }
            detect(lines);
        }
        glyphs.clear();
        super.endPage(page);
    }

    /** 大于正常词间空白的间隔才视为列界。普通英文词间距保留为空格。 */
    private List<Span> spans(List<TextPosition> line) {
        line.sort(new Comparator<TextPosition>() {
            public int compare(TextPosition a, TextPosition b) {
                return Float.compare(a.getXDirAdj(), b.getXDirAdj());
            }
        });
        List<Span> result = new ArrayList<>();
        var text = new StringBuilder();
        float start = 0;
        float end = 0;
        boolean bold = false;
        for (TextPosition glyph : line) {
            float x = glyph.getXDirAdj();
            float gap = x - end;
            float space = Math.max(1f, glyph.getWidthOfSpace());
            if (!text.isEmpty() && gap > Math.max(10f, 2.8f * space)) {
                result.add(new Span(start, end, text.toString(), bold));
                text.setLength(0);
                bold = false;
            }
            if (text.isEmpty()) start = x;
            else if (gap >= space * 0.55f) text.append(' ');
            text.append(glyph.getUnicode());
            String font = glyph.getFont().getName();
            if (font != null && font.toLowerCase(java.util.Locale.ROOT).contains("bold")) bold = true;
            end = x + glyph.getWidthDirAdj();
        }
        result.add(new Span(start, end, text.toString(), bold));
        return result;
    }

    /** 表头候选须为 3 到 32 个短且唯一的字段，并有明显字体或字段语义信号。 */
    private boolean heading(List<Span> spans) {
        if (spans.size() < 3 || spans.size() > 32) return false;
        int signals = 0;
        Set<String> unique = new HashSet<>();
        for (Span span : spans) {
            if (span.text.length() > 60 || !unique.add(span.text) || span.text.matches("[0-9.,:%/ -]+")) return false;
            if (span.bold || span.text.matches("(?i).*(编号|序号|名称|类别|金额|数量|状态|时间|日期|姓名|地区|单价|价格|code|name|amount|price|status|region|date|qty|item|id).*"))
                signals++;
        }
        return signals >= 2;
    }

    /** 用列左端或右端对齐比对表头。候选冲突、跨越邻列时拒绝自动归属。 */
    private int alignment(Span value, List<Span> header) {
        int target = -1;
        for (int c = 0; c < header.size(); c++) {
            Span anchor = header.get(c);
            if (Math.abs(value.x - anchor.x) > 6 && Math.abs(value.end - anchor.end) > 5) continue;
            if (target != -1 || (c + 1 < header.size() && value.end > header.get(c + 1).x)) return -1;
            target = c;
        }
        return target;
    }

    /**
     * 逐行验证同一组列。至少需要三条数据、两条满行。缺列、短距折行和中途错位会降低可信度。
     * 一旦离开连续区域就停止，不能把别的表或页脚计入当前表。
     *
     * @param lines 本页按纵坐标排序的物理文字行
     */
    private void detect(List<Line> lines) {
        for (int i = 0; i + 3 < lines.size(); i++) {
            Line start = lines.get(i);
            var header = start.cells;
            if (!heading(header)) continue;
            List<List<String>> rows = new ArrayList<>();
            boolean reliable = true;
            int complete = 0;
            int last = i;
            for (int j = i + 1; j < lines.size(); j++) {
                Line line = lines.get(j);
                float gap = line.y - lines.get(last).y;
                if (gap > 60) break;
                String[] mapped = new String[header.size()];
                Arrays.fill(mapped, "");
                boolean aligned = true;
                for (Span item : line.cells) {
                    int at = alignment(item, header);
                    if (at < 0 || !mapped[at].isEmpty()) { aligned = false; break; }
                    mapped[at] = item.text;
                }
                if (!aligned) { reliable = false; break; }
                if (line.cells.size() == 1) {
                    if (gap > 16 || rows.isEmpty() || !mapped[0].isEmpty()) { reliable = false; break; }
                    List<String> previous = rows.get(rows.size() - 1);
                    for (int k = 1; k < mapped.length; k++) {
                        if (!mapped[k].isEmpty()) previous.set(k, (previous.get(k) + "\n" + mapped[k]).trim());
                    }
                    reliable = false;
                } else {
                    if (heading(line.cells) && line.cells.equals(header)) { reliable = false; break; }
                    if (line.cells.size() == header.size()) complete++;
                    else reliable = false;
                    rows.add(Arrays.asList(mapped));
                }
                last = j;
            }
            if (rows.size() < 3 || complete < 2 || complete * 2 < rows.size()) continue;
            List<String> labels = new ArrayList<>();
            for (Span cell : header) {
                labels.add(cell.text);
            }
            regions.add(new Area(getCurrentPageNo(), Math.round(start.y), Math.round(lines.get(last).y),
                    labels, rows, reliable));
            i = last;
        }
    }
}
