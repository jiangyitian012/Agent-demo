package com.aic4j.rag;

import com.benjaminwan.ocrlibrary.OcrResult;
import io.github.mymonstercat.Model;
import io.github.mymonstercat.ocr.InferenceEngine;
import io.github.mymonstercat.ocr.config.ParamConfig;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import javax.imageio.ImageIO;

/**
 * 短生命周期的本地 OCR 工作进程。仅处理父进程生成的图片文件，不访问数据库或网络。
 *
 * <p>第三方 SDK 的便捷方法会记录识别文本，因此仅用固定的合成图片初始化模型，
 * 真实图片调用底层推理方法并通过标准输出返回编码结果。
 */
public final class RagOcrWorker {
    private RagOcrWorker() {}

    /**
     * 依次识别命令行指定的图片，并输出带序号的编码结果。
     *
     * @param args 父进程在独立临时目录创建的图片路径列表
     * @throws Exception 初始化或识别失败时由进程返回非零状态
     */
    public static void main(String[] args) throws Exception {
        if (args.length == 0 || args.length > 10) throw new IllegalArgumentException("图片数量无效");
        InferenceEngine engine = InferenceEngine.getInstance(Model.ONNX_PPOCR_V4);
        // 初始化图片只包含固定英文，不含用户数据，避免 SDK 便捷方法记录真实 OCR 内容。
        Path warmup = Path.of(System.getProperty("java.io.tmpdir"), "aic4j-ocr-init.png");
        BufferedImage image = new BufferedImage(180, 70, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setColor(Color.BLACK);
        graphics.drawString("INITIALIZE", 15, 40);
        graphics.dispose();
        ImageIO.write(image, "png", warmup.toFile());
        engine.runOcr(warmup.toString());
        ParamConfig config = ParamConfig.getDefaultConfig();
        for (int index = 0; index < args.length; index++) {
            OcrResult result = engine.detect(args[index], config.getPadding(), config.getMaxSideLen(),
                    config.getBoxScoreThresh(), config.getBoxThresh(), config.getUnClipRatio(),
                    config.isDoAngle(), config.isMostAngle());
            if (result == null || result.getStrRes() == null) throw new IllegalStateException("OCR 未返回结果");
            String encoded = Base64.getEncoder().encodeToString(result.getStrRes().getBytes(StandardCharsets.UTF_8));
            System.out.println("AIC4J_OCR_RESULT_" + index + ":" + encoded);
        }
    }
}
