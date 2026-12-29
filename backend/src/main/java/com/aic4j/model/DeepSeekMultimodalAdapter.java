package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 按当前项目配置的 DeepSeek 工具接口路径调用语音识别、语音合成和文档 OCR。
 * 在发送前限制文件或文本大小，返回时检查必要字段、音频文件头及 OCR 页码完整性。
 */
@Component
public class DeepSeekMultimodalAdapter implements MultimodalAdapter {
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ObjectMapper json;
    private final URI baseUrl;

    /**
     * 使用项目配置的 DeepSeek 默认地址创建适配器。
     *
     * @param json JSON 序列化和解析工具
     */
    @Autowired
    public DeepSeekMultimodalAdapter(ObjectMapper json) {
        this(json, URI.create("https://api.deepseek.com"));
    }

    /**
     * 创建指定基础地址的适配器，便于测试注入本地模拟服务。
     *
     * @param json JSON 序列化和解析工具
     * @param baseUrl 工具接口基础 URI
     */
    DeepSeekMultimodalAdapter(ObjectMapper json, URI baseUrl) {
        this.json = json;
        this.baseUrl = baseUrl;
    }

    /**
     * 声明当前适配器对应的服务商编码。
     *
     * @return DEEPSEEK
     */
    public String provider() {
        return "DEEPSEEK";
    }

    /**
     * 检查音频大小和 WAV、Ogg 文件头，提交语音识别并校验返回的文本字段。
     * 文件名由检测到的格式确定，传入的原文件名不参与本方法的格式判断。
     *
     * @param key 本次请求使用的模型接口密钥
     * @param audio 非空且不超过 8 MB 的音频字节
     * @param filename 原始文件名；当前实现不使用此参数
     * @return 识别文本、时长和请求标识
     */
    public Map<String, Object> recognizeSpeech(String key, byte[] audio, String filename) {
        if (audio == null || audio.length == 0 || audio.length > 8 * 1024 * 1024)
            throw new IllegalArgumentException("音频为空或超过 8MB");
        boolean wav = audio.length >= 12 && ascii(audio, 0, "RIFF") && ascii(audio, 8, "WAVE");
        boolean ogg = audio.length >= 4 && ascii(audio, 0, "OggS");
        if (!wav && !ogg) throw new IllegalArgumentException("语音识别仅支持 16 位 PCM WAV 或 Ogg Opus");
        JsonNode response = multipart("asr", key, audio, wav ? "audio.wav" : "audio.ogg", Map.of());
        if (!response.path("text").isTextual()) throw new IllegalStateException("语音识别未返回有效文本");
        return Map.of(
                "text",
                response.path("text").asText(),
                "durationMs",
                response.path("duration_ms").asLong(0),
                "requestId",
                response.path("request_id").asText(""));
    }

    /**
     * 提交语音合成请求，检查 WAV 文件头，并在长度字段可用时检查响应是否截断。
     *
     * @param key 本次请求使用的模型接口密钥
     * @param text 1 至 10000 字符的朗读文本
     * @param voice 音色，当前实现接受 stella 或 tide
     * @return WAV 音频字节
     */
    public byte[] synthesizeSpeech(String key, String text, String voice) {
        if (text == null || text.isBlank() || text.length() > 10000)
            throw new IllegalArgumentException("朗读文本须为 1 至 10000 字符");
        if (!List.of("stella", "tide").contains(voice)) throw new IllegalArgumentException("音色无效");
        try {
            byte[] body =
                    json.writeValueAsBytes(
                            Map.of(
                                    "text",
                                    text,
                                    "voice_id",
                                    voice,
                                    "format",
                                    "wav",
                                    "filter_markdown",
                                    true));
            if (body.length > 65536) throw new IllegalArgumentException("朗读请求超过 64KB");
            HttpRequest request =
                    HttpRequest.newBuilder(baseUrl.resolve("/v1/tools/tts"))
                            .timeout(Duration.ofSeconds(120))
                            .header("Authorization", "Bearer " + key)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                            .build();
            HttpResponse<byte[]> response =
                    client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            checkStatus(response.statusCode(), "语音合成");
            byte[] audio = response.body();
            if (audio == null
                    || audio.length < 44
                    || !ascii(audio, 0, "RIFF")
                    || !ascii(audio, 8, "WAVE"))
                throw new IllegalStateException("语音合成未返回有效 WAV 音频");
            long declared =
                    Integer.toUnsignedLong(
                            java.nio.ByteBuffer.wrap(audio, 4, 4)
                                    .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                    .getInt());
            if (declared != 0 && declared != 0xffffffffL && declared + 8 > audio.length)
                throw new IllegalStateException("语音合成响应不完整，请重试");
            return audio;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("语音合成已中断", error);
        } catch (IllegalArgumentException | IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("语音合成连接失败，请检查网络和密钥", error);
        }
    }

    /**
     * 提交文档或图片进行 OCR，按页码排序并检查页数、页码连续性和每页完成状态。
     * 去除识别输出中的定位标记后，按物理页码拼接文本，供后续知识分片保留来源。
     *
     * @param key 本次请求使用的模型接口密钥
     * @param document 非空且不超过 32 MB 的文档或图片字节
     * @param filename 用于校验支持格式的原文件名
     * @return 带页码标题的 OCR 正文
     */
    public String recognizeDocument(String key, byte[] document, String filename) {
        if (document == null || document.length == 0 || document.length > 32 * 1024 * 1024)
            throw new IllegalArgumentException("文档为空或超过本平台 32MB 上限");
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (!lower.matches(".*\\.(pdf|doc|docx|ppt|pptx|png|jpg|jpeg|webp|gif|bmp|tif|tiff)$"))
            throw new IllegalArgumentException("OCR 不支持该文件格式");
        JsonNode result =
                multipart("ocr", key, document, filename, Map.of("purpose", "text_recognition"));
        JsonNode pages = result.path("pages");
        if (!pages.isArray()
                || pages.isEmpty()
                || result.path("page_count").asInt(-1) != pages.size())
            throw new IllegalStateException("OCR 未返回完整页面结果");
        List<JsonNode> ordered = new ArrayList<JsonNode>();
        for (JsonNode page : pages) ordered.add(page);
        Collections.sort(ordered, new Comparator<JsonNode>()
        {
            /**
             * 按 OCR 页面的零起始 index 对结果升序排序。
             *
             * @param first 第一页的 JSON 数据
             * @param second 第二页的 JSON 数据
             * @return 页码比较结果
             */
            public int compare(JsonNode first, JsonNode second) {
                return Integer.compare(first.path("index").asInt(-1), second.path("index").asInt(-1));
            }
        });
        StringBuilder text = new StringBuilder();
        int expectedPage = 0;
        for (JsonNode page : ordered) {
            if (!page.path("index").isIntegralNumber() || page.path("index").asInt(-1) != expectedPage++)
                throw new IllegalStateException("OCR 页面序号重复或缺失，请检查识别结果");
            if (!"stop".equals(page.path("finish_reason").asText()))
                throw new IllegalStateException("OCR 某页内容不完整，请拆分文档后重试");
            String content =
                    page.path("text")
                            .asText("")
                            .replaceAll("(?s)<｜(?:ref|box)｜>.*?<｜/(?:ref|box)｜>", "")
                            .replaceAll("<｜/?(?:det|ref|box)｜>", "")
                            .trim();
            if (!content.isBlank())
                text.append("\n\n## 第 ")
                        .append(page.path("index").asInt() + 1)
                        .append(" 页\n\n")
                        .append(content);
            if (text.length() >= 2_000_000)
                throw new IllegalStateException("OCR 结果超过 200 万字符，请拆分文档后上传");
        }
        if (text.isEmpty()) throw new IllegalStateException("OCR 没有识别到文字");
        return text.toString().trim();
    }

    /**
     * 构造 multipart 请求并向指定能力路径上传文件，检查 HTTP 状态及响应中的错误字段。
     * 文件名中的换行、引号和路径分隔符会被替换，线程中断时恢复中断标志。
     *
     * @param capability 接口路径中的能力名称，如 asr 或 ocr
     * @param key 本次请求使用的模型接口密钥
     * @param bytes 文件字节
     * @param filename 上传文件名
     * @param fields 随文件一同提交的附加表单字段
     * @return 接口返回的 JSON 对象
     */
    private JsonNode multipart(
            String capability,
            String key,
            byte[] bytes,
            String filename,
            Map<String, String> fields) {
        String boundary = "aic4j-" + UUID.randomUUID();
        try {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (Map.Entry<String, String> field : fields.entrySet()) {
                body.write(
                        ("--"
                                        + boundary
                                        + "\r\nContent-Disposition: form-data; name=\""
                                        + field.getKey()
                                        + "\"\r\n\r\n"
                                        + field.getValue()
                                        + "\r\n")
                                .getBytes(StandardCharsets.UTF_8));
            }
            String safe =
                    filename == null ? "upload.bin" : filename.replaceAll("[\\r\\n\"\\\\/]", "_");
            body.write(
                    ("--"
                                    + boundary
                                    + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                                    + safe
                                    + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                            .getBytes(StandardCharsets.UTF_8));
            body.write(bytes);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            HttpRequest request =
                    HttpRequest.newBuilder(baseUrl.resolve("/v1/tools/" + capability))
                            .timeout(Duration.ofSeconds("ocr".equals(capability) ? 200 : 120))
                            .header("Authorization", "Bearer " + key)
                            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                            .build();
            HttpResponse<String> response =
                    client.send(
                            request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            checkStatus(response.statusCode(), capability.toUpperCase(Locale.ROOT));
            JsonNode result = json.readTree(response.body());
            if (result.has("error"))
                throw new IllegalStateException(
                        capability.toUpperCase(Locale.ROOT) + " 识别失败，请检查账户权限或重试");
            return result;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("识别已中断", error);
        } catch (IllegalArgumentException | IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                    capability.toUpperCase(Locale.ROOT) + " 连接失败，请检查网络和密钥", error);
        }
    }

    /**
     * 检查字节数组指定位置是否包含预期 ASCII 文件头。
     *
     * @param bytes 待检查的文件字节
     * @param offset 文件头起始偏移
     * @param expected 期望的 ASCII 文本
     * @return 字节范围足够且内容逐字匹配时为 true
     */
    private boolean ascii(byte[] bytes, int offset, String expected) {
        if (bytes.length < offset + expected.length()) return false;
        for (int i = 0; i < expected.length(); i++)
            if (bytes[offset + i] != (byte) expected.charAt(i)) return false;
        return true;
    }

    /**
     * 检查服务商 HTTP 状态码，非 2xx 时抛出包含操作名称的异常。
     *
     * @param status HTTP 响应状态码
     * @param operation 语音或识别操作名称
     */
    private void checkStatus(int status, String operation) {
        if (status < 200 || status >= 300)
            throw new IllegalStateException(operation + " 返回 HTTP " + status + "，请检查密钥、余额、权限和输入格式");
    }
}
