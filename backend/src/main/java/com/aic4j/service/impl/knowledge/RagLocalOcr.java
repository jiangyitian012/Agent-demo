package com.aic4j.service.impl.knowledge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import org.springframework.stereotype.Component;

/**
 * 调用独立本地 Java 进程执行 OCR，隔离原生库和其临时文件。
 *
 * <p>本服务仅接受由当前导入任务创建的本地图片路径；工作进程不连接数据库或外部模型。
 * 解析结果只在进程间传递，不写入应用日志。
 */
@Component
public class RagLocalOcr {
    private static final int MAX_BATCH = 10;
    private final RagImportProgress progress;

    /** 注入租户与任务范围内的识别断点服务。 */
    public RagLocalOcr(RagImportProgress progress) { this.progress = progress; }
    private static final long TIMEOUT_SECONDS = 120;

    /**
     * 在当前任务的临时目录中调用本地 OCR，按输入顺序返回识别文字。
     *
     * @param images 需要识别的图片路径，必须位于当前任务目录
     * @param taskDirectory 当前任务独占的临时目录
     * @return 与图片数量和顺序相同的识别文本列表
     * @throws IOException 工作进程失败、超时或返回结果缺失时抛出
     */
    public List<String> recognize(List<Path> images, Path taskDirectory) throws IOException {
        List<String> result = new ArrayList<>();
        for (int start = 0; start < images.size(); start += MAX_BATCH) {
            int end = Math.min(start + MAX_BATCH, images.size());
            List<Path> pending = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            java.util.Map<String, Integer> offsets = new java.util.HashMap<>();
            List<Integer> slots = new ArrayList<>();
            // 断点键仅在当前租户的当前任务生效。即使批次断点命中不连续，也按原页序回填。
            for (Path item : images.subList(start, end)) {
                Path image = item.toRealPath();
                if (!image.startsWith(taskDirectory.toRealPath())) throw new IllegalArgumentException("图片不属于当前任务");
                String hash = progress.key(image);
                String cached = progress.find(hash);
                result.add(cached);
                if (cached != null) {
                    slots.add(-1);
                    continue;
                }
                if (hash.isEmpty() || !offsets.containsKey(hash)) {
                    offsets.put(hash, pending.size());
                    pending.add(image);
                    keys.add(hash);
                }
                slots.add(offsets.get(hash));
            }
            if (pending.isEmpty()) continue;
            List<String> recognized = runBatch(pending, taskDirectory, start);
            for (int i = 0; i < keys.size(); i++) progress.save(keys.get(i), recognized.get(i));
            for (int i = 0; i < slots.size(); i++) {
                if (slots.get(i) >= 0) result.set(start + i, recognized.get(slots.get(i)));
            }
        }
        return result;
    }

    /**
     * 将一批图片交给受限的独立 JVM；输出文件只保存到当前任务目录。
     *
     * @param images 当前批次的图片路径
     * @param taskDirectory 当前任务独占的临时目录
     * @param offset 批次起始位置，用于区分临时文件名
     * @return 当前批次的识别结果
     * @throws IOException 工作进程启动、执行或返回解析失败时抛出
     */
    private List<String> runBatch(List<Path> images, Path taskDirectory, int offset) throws IOException {
        Path folder = Files.createDirectory(taskDirectory.resolve("ocr-" + offset));
        Path stdout = folder.resolve("stdout.txt");
        Path stderr = folder.resolve("stderr.txt");
        String classPath = System.getProperty("java.class.path");
        List<String> command = new ArrayList<String>();
        String executable = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        command.add(Path.of(System.getProperty("java.home"), "bin", executable).toString());
        command.add("-Djava.awt.headless=true");
        command.add("-Djava.io.tmpdir=" + folder);
        if (isExecutableBootJar(classPath)) {
            command.add("-Dloader.main=com.aic4j.rag.RagOcrWorker");
            command.add("-cp");
            command.add(classPath);
            command.add("org.springframework.boot.loader.launch.PropertiesLauncher");
        } else {
            command.add("-cp");
            command.add(classPath);
            command.add("com.aic4j.rag.RagOcrWorker");
        }
        for (Path image : images) {
            Path absolute = image.toAbsolutePath().normalize();
            if (!absolute.startsWith(taskDirectory.toAbsolutePath().normalize()))
                throw new IllegalArgumentException("OCR 图片不属于当前导入任务");
            command.add(absolute.toString());
        }
        ProcessBuilder builder = new ProcessBuilder(command).redirectOutput(stdout.toFile())
                .redirectError(stderr.toFile());
        // 工作进程不需要应用密钥或数据库凭据，只保留系统加载原生库必需的环境变量。
        java.util.Map<String, String> environment = builder.environment();
        java.util.Iterator<String> names = environment.keySet().iterator();
        while (names.hasNext()) {
            String name = names.next();
            if (!"SystemRoot".equalsIgnoreCase(name) && !"WINDIR".equalsIgnoreCase(name)
                    && !"PATH".equalsIgnoreCase(name) && !"LANG".equalsIgnoreCase(name)) names.remove();
        }
        environment.put("TMP", folder.toString());
        environment.put("TEMP", folder.toString());
        Process process = builder.start();
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("本地 OCR 处理超时");
            }
            if (process.exitValue() != 0) throw new IOException("本地 OCR 初始化或识别失败");
            if (Files.size(stdout) > 10L * 1024 * 1024) throw new IOException("本地 OCR 输出超过允许大小");
            // 原生库可能按系统编码输出日志；以单字节编码读取后只解析 ASCII 标识及 Base64。
            List<String> lines = Files.readAllLines(stdout, StandardCharsets.ISO_8859_1);
            String[] texts = new String[images.size()];
            for (String line : lines) {
                int marker = line.indexOf("AIC4J_OCR_RESULT_");
                if (marker < 0) continue;
                int colon = line.indexOf(':', marker);
                if (colon < 0) continue;
                int index = Integer.parseInt(line.substring(marker + "AIC4J_OCR_RESULT_".length(), colon));
                if (index < 0 || index >= texts.length || texts[index] != null)
                    throw new IOException("本地 OCR 返回序号无效");
                texts[index] = new String(Base64.getDecoder().decode(line.substring(colon + 1)), StandardCharsets.UTF_8);
            }
            List<String> result = new ArrayList<String>();
            for (String text : texts) {
                if (text == null) throw new IOException("本地 OCR 返回结果不完整");
                result.add(text);
            }
            return result;
        } catch (InterruptedException error) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("本地 OCR 被中断", error);
        } catch (IllegalArgumentException error) {
            throw new IOException("本地 OCR 结果格式无效", error);
        }
    }

    /**
     * 判断当前类路径是否为 Spring Boot 可执行 JAR，用于选择工作进程的启动方式。
     *
     * @param classPath 当前 JVM 类路径
     * @return 只包含一个 Spring Boot 启动 JAR 时为 true
     */
    private boolean isExecutableBootJar(String classPath) {
        if (classPath == null || classPath.contains(java.io.File.pathSeparator) || !classPath.endsWith(".jar"))
            return false;
        try (JarFile file = new JarFile(classPath)) {
            return file.getJarEntry("org/springframework/boot/loader/launch/PropertiesLauncher.class") != null;
        } catch (IOException error) {
            return false;
        }
    }
}
