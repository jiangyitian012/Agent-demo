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

/** 适配 DeepSeek 官方独立 ASR、TTS 与 OCR 工具接口。 */
@Component
public class DeepSeekMultimodalAdapter implements MultimodalAdapter {
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ObjectMapper json;
    private final URI baseUrl;

    @Autowired
    public DeepSeekMultimodalAdapter(ObjectMapper json) {
        this(json, URI.create("https://api.deepseek.com"));
    }

    /** 测试可注入本地模拟服务；生产地址固定为官方域名。 */
    DeepSeekMultimodalAdapter(ObjectMapper json, URI baseUrl) {
        this.json = json;
        this.baseUrl = baseUrl;
    }

    public String provider() {
        return "DEEPSEEK";
    }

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
        StringBuilder text = new StringBuilder();
        for (JsonNode page : pages) {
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

    private boolean ascii(byte[] bytes, int offset, String expected) {
        if (bytes.length < offset + expected.length()) return false;
        for (int i = 0; i < expected.length(); i++)
            if (bytes[offset + i] != (byte) expected.charAt(i)) return false;
        return true;
    }

    private void checkStatus(int status, String operation) {
        if (status < 200 || status >= 300)
            throw new IllegalStateException(operation + " 返回 HTTP " + status + "，请检查密钥、余额、权限和输入格式");
    }
}
