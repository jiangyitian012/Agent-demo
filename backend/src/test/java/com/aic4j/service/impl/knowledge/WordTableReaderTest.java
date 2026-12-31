package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.aic4j.model.KnowledgeChunkDraft;
import com.aic4j.model.RagStructuredTable;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/**
 * 直接生成带有嵌套结构的 OOXML，经过与线上相同的 POI 读取路径验证表格边界。
 * 样本没有图片和外部关系，不需要模型或客户文档。
 */
class WordTableReaderTest {
    /** 只解析原生文字结构，若错误地进入 OCR 分支则用例会失败。 */
    private final RagDocumentParser parser = new RagDocumentParser(null);

    /** 同一格中两个子表的表头、来源和数据行必须独立，外层不允许二次求和。 */
    @Test
    void keepsSiblingTablesSeparateAndParentUncountable() throws IOException {
        String details = paragraph("审计批次") + table("金额", paragraph("9517"))
                + table("数量", paragraph("3579")) + paragraph("已核对");
        RagDocumentParser.Result result = parse(table("汇总", details));
        List<RagStructuredTable> tables = result.tables();
        assertEquals(3, tables.size());
        assertEquals("金额", tables.get(0).columns().get(0).header());
        assertEquals("9517", tables.get(0).rows().get(0).cells().get(0).value());
        assertEquals("3579", tables.get(1).rows().get(0).cells().get(0).value());
        assertTrue(tables.get(0).reliable() && tables.get(1).reliable());
        assertTrue(tables.get(1).name().endsWith("/行2列1/子表2"));
        assertFalse(tables.get(2).reliable());
        assertEquals("审计批次\n已核对", tables.get(2).rows().get(0).cells().get(0).value());
        int hits = 0;
        for (KnowledgeChunkDraft part : result.chunks()) {
            if (part.text().contains("9517")) {
                hits++;
                assertTrue(part.text().contains("行2列1/子表1"));
                assertFalse(part.text().contains("3579"));
            }
        }
        assertEquals(1, hits);
    }

    /** 正文内容控件保留展示值，布局用空行不能被误判为可统计的表头。 */
    @Test
    void keepsFormTextAndSkipsEmptyLayout() throws IOException {
        String form = "<w:sdt><w:sdtPr/><w:sdtContent>" + paragraph("审批编号 H271")
                + "</w:sdtContent></w:sdt>";
        RagDocumentParser.Result result = parse(form + table("", paragraph("只有正文")));
        assertTrue(result.chunks().get(0).text().contains("H271"));
        assertTrue(result.tables().isEmpty());
        assertFalse(result.warnings().isEmpty());
    }

    /** 表单单元格没有稳定的数值语义，仍须保留其列号，右侧普通列不能左移。 */
    @Test
    void preservesControlColumnPosition() throws IOException {
        String form = "<w:sdt><w:sdtPr/><w:sdtContent><w:tc>" + paragraph("人工确认")
                + "</w:tc></w:sdtContent></w:sdt>";
        String xml = "<w:tbl><w:tr><w:tc>" + paragraph("状态") + "</w:tc><w:tc>" + paragraph("数量")
                + "</w:tc></w:tr><w:tr>" + form + "<w:tc>" + paragraph("33") + "</w:tc></w:tr></w:tbl>";
        RagStructuredTable sheet = parse(xml).tables().get(0);
        assertFalse(sheet.reliable());
        assertTrue(sheet.rows().get(0).cells().get(0).value().contains("人工确认"));
        assertEquals("33", sheet.rows().get(0).cells().get(1).value());
    }

    /** 超过安全深度时整份导入失败，不能把前八层伪装成完整结果。 */
    @Test
    void rejectsNinthLevel() throws IOException {
        String body = paragraph("底部");
        for (int i = 0; i < 9; i++) body = table("层级", body);
        try {
            parse(body);
            fail("不应放行九层嵌套表");
        } catch (IllegalArgumentException error) {
            assertTrue(error.getMessage().contains("8 层"));
        }
    }


    /** 只有可信度量列生成十进制值。文本匹配仍按原文处理，前后空格不会被覆盖。 */
    @Test
    void infersOnlyReliableMeasureColumns() throws IOException {
        RagStructuredTable amount = parse(table("金额（元）", paragraph(" 12.50 "))).tables().get(0);
        RagStructuredTable.Cell sample = amount.rows().get(0).cells().get(0);
        var item = new DocumentMeasures(amount).convert(sample, true);
        assertEquals("NUMBER", item.type());
        assertEquals("12.50", item.number().toPlainString());
        assertEquals(" 12.50 ", item.raw());
        for (String label : List.of("手机号", "客户编号", "订单号", "编号")) {
            RagStructuredTable id = parse(table(label, paragraph("13900000001"))).tables().get(0);
            assertEquals("TEXT", new DocumentMeasures(id).convert(id.rows().get(0).cells().get(0), true).type());
        }
    }

    /** 任一异常值都应让整列保留文本，不能只汇总看起来像数字的部分。 */
    @Test
    void mixedValuesKeepTheWholeColumnTextual() throws IOException {
        for (String ambiguous : List.of("0012", "1.25%", "1/2", "1e8", "12 元", "暂缺", "15\n20")) {
            String tail = "<w:tr><w:tc>" + paragraph(ambiguous) + "</w:tc></w:tr></w:tbl>";
            RagStructuredTable data = parse(table("数量", paragraph("10")).replace("</w:tbl>", tail)).tables().get(0);
            DocumentMeasures measures = new DocumentMeasures(data);
            for (RagStructuredTable.Row row : data.rows()) {
                assertEquals("TEXT", measures.convert(row.cells().get(0), true).type());
            }
        }
    }

    /** @return 包含固定测试文本的 Word 段落，不接收外部输入 */
    private String paragraph(String value) {
        return "<w:p><w:r><w:t>" + value + "</w:t></w:r></w:p>";
    }

    /** @return 有一行表头、一行正文的单列表，正文允许继续放入子表 */
    private String table(String header, String body) {
        return "<w:tbl><w:tr><w:tc>" + paragraph(header) + "</w:tc></w:tr>"
                + "<w:tr><w:tc>" + body + "<w:p/></w:tc></w:tr></w:tbl>";
    }

    /**
     * @param body 仅包含测试结构的正文 XML
     * @return 样本实际解析出的分片、快照和提示
     * @throws IOException DOCX 打包或解析失败
     */
    private RagDocumentParser.Result parse(String body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            part(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                      <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>""");
            part(zip, "_rels/.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="doc" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                    </Relationships>""");
            part(zip, "word/document.xml", "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                    + "<w:body>" + body + "</w:body></w:document>");
        }
        return parser.parse(bytes.toByteArray(), "结构验收.docx");
    }

    /** 将一份 XML 按 UTF-8 写入样本包，不在磁盘上留下测试文档。 */
    private void part(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
