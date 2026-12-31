package com.aic4j.service.impl.knowledge;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/**
 * 生成可重复的压力和版面验收原件，不访问业务库，也不生成模型回答。
 * <p>只创建新文件。工作表第 n 条的金额为 n，偶数行标记为 EAST，便于独立验算。
 */
public final class RagLoadSamples {
    /**
     * 在指定的独立空目录生成合成样本，输出目录已存在时拒绝覆盖。
     *
     * @param args 第一个参数为本次验收的新目录
     * @throws Exception 输出路径、PDF 或工作簿生成失败
     */
    public static void main(String[] args) throws Exception {
        Path folder = Files.createDirectory(Path.of(args[0]));
        workbook(folder.resolve("stress.xlsx"), 6000);
        workbook(folder.resolve("over.xlsx"), 100001);
        borderless(folder.resolve("borderless.pdf"));
        raster(folder.resolve("scans.pdf"));
    }

    /** 只保留最近 64 行，生成长编号、分组和连续金额，用于验证批次边界。 */
    private static void workbook(Path path, int count) throws Exception {
        try (var book = new SXSSFWorkbook(64);
                var output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
            var sheet = book.createSheet("合成压力表");
            var headers = sheet.createRow(0);
            String[] names = {"压测编号", "压测区域", "压测金额", "压测备注"};
            for (int i = 0; i < names.length; i++) headers.createCell(i).setCellValue(names[i]);
            for (int i = 1; i <= count; i++) {
                var row = sheet.createRow(i);
                row.createCell(0).setCellValue("000123456789012345-" + i);
                row.createCell(1).setCellValue(i % 2 == 0 ? "EAST" : "WEST");
                row.createCell(2).setCellValue(i);
                row.createCell(3).setCellValue("验收批次 " + (i / 100) + "，合成记录");
            }
            book.write(output);
        }
    }

    /** 生成多页无边框表，第二页含折行和缺值，第三页为普通双栏反例。 */
    static void borderless(Path file) throws Exception {
        try (var pdf = new PDDocument()) {
            for (int pageNo = 1; pageNo <= 4; pageNo++) {
                var page = new PDPage();
                pdf.addPage(page);
                try (var out = new PDPageContentStream(pdf, page)) {
                    if (pageNo == 3) {
                        for (int i = 0; i < 8; i++) {
                            put(out, 55, 710 - 18 * i, "Left paragraph about lakes and hills.", false);
                            put(out, 320, 710 - 18 * i, "Right paragraph about rain and sun.", false);
                        }
                        continue;
                    }
                    put(out, 55, 750, "Order report  " + pageNo, false);
                    int[] xs = {55, 175, 300, 460};
                    String[] heads = {"Item", "Region", "Description", "Amount"};
                    for (int c = 0; c < 4; c++) put(out, xs[c], 710, heads[c], true);
                    for (int i = 1; i <= 8; i++) {
                        int y = 710 - 34 * i;
                        put(out, xs[0], y, "REF-" + pageNo + "0" + i, false);
                        if (i != 3 || pageNo != 2) put(out, xs[1], y, i % 2 == 0 ? "WEST" : "EAST", false);
                        put(out, xs[2], y, "Item name " + i, false);
                        if (i == 4 && pageNo == 2) put(out, xs[2], y - 13, "second line", false);
                        put(out, xs[3], y, String.valueOf(17 * i), false);
                    }
                }
            }
            pdf.save(file.toFile());
        }
    }

    /** 将一段文字写到给定基线位置，不绘制任何单元格边框。 */
    private static void put(PDPageContentStream out, int x, int y, String value, boolean bold) throws Exception {
        out.beginText();
        out.setFont(bold ? PDType1Font.HELVETICA_BOLD : PDType1Font.HELVETICA, 11);
        out.newLineAtOffset(x, y);
        out.showText(value);
        out.endText();
    }

    /** 模拟难以压缩的扫描背景，每页带不同的文字标识，防止重复图像命中同一断点。 */
    private static void raster(Path file) throws Exception {
        var random = new java.util.Random(412);
        try (var pdf = new PDDocument()) {
            for (int pageNo = 1; pageNo <= 8; pageNo++) {
                var page = new PDPage();
                pdf.addPage(page);
                var image = new BufferedImage(1200, 1500, BufferedImage.TYPE_INT_RGB);
                int[] pixels = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
                for (int k = 0; k < pixels.length; k++) pixels[k] = 0xe0e0e0 | (random.nextInt() & 0x1f1f1f);
                var g = image.createGraphics();
                g.setFont(new Font("Arial", Font.BOLD, 86));
                g.setColor(Color.BLACK);
                g.drawString("BATCH " + (61000 + pageNo), 110, 400);
                g.dispose();
                try (var out = new PDPageContentStream(pdf, page)) {
                    out.drawImage(LosslessFactory.createFromImage(pdf, image), 6, 12, 600, 750);
                }
            }
            pdf.save(file.toFile());
        }
    }
}
