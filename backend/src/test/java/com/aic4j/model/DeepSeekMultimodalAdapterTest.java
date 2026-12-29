package com.aic4j.model;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 使用本地 HTTP 模拟验证官方多模态协议，不输出或访问真实密钥。 */
class DeepSeekMultimodalAdapterTest {
    private HttpServer server;
    private DeepSeekMultimodalAdapter adapter;
    private Handler handler;

    /**
     * 执行Deep Seek Multimodal适配器测试操作处理并返回相应结果。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        handler = new Handler();
        server.createContext("/v1/tools", handler);
        server.start();
        adapter =
                new DeepSeekMultimodalAdapter(
                        new ObjectMapper(),
                        URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
    }

    /**
     * 删除或清理Deep Seek Multimodal适配器测试操作。
     */
    @AfterEach
    void stop() {
        server.stop(0);
    }

    /**
     * 验证语音识别请求上传音频文件并解析返回的文本。
     */
    @Test
    void asrUsesFileMultipartAndParsesText() {
        Map<String, Object> result = adapter.recognizeSpeech("test-key", wav(), "voice.wav");
        assertEquals("测试语音", result.get("text"));
        assertEquals(1000L, result.get("durationMs"));
        assertTrue(handler.contentType.startsWith("multipart/form-data; boundary="));
        assertTrue(handler.body.contains("name=\"file\""));
        assertEquals("Bearer test-key", handler.authorization);
    }

    /**
     * 验证语音合成使用 JSON 请求，并检查返回的音频数据。
     */
    @Test
    void ttsUsesJsonAndChecksAudio() {
        byte[] audio = adapter.synthesizeSpeech("test-key", "你好", "tide");
        assertEquals(46, audio.length);
        assertTrue(handler.body.contains("\"voice_id\":\"tide\""));
        assertTrue(handler.contentType.contains("application/json"));
        handler.truncated = true;
        try {
            adapter.synthesizeSpeech("test-key", "你好", "tide");
            fail("不完整 WAV 必须失败");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("不完整"));
        }
    }

    /**
     * 验证 OCR 请求的用途字段，并拒绝不完整的分页结果。
     */
    @Test
    void ocrUsesPurposeAndRejectsTruncatedPages() {
        String text = adapter.recognizeDocument("test-key", new byte[] {1, 2, 3}, "test.pdf");
        assertTrue(text.contains("识别文本"));
        assertFalse(text.contains("box"));
        assertTrue(handler.body.contains("name=\"purpose\""));
        assertTrue(handler.body.contains("text_recognition"));
        handler.truncated = true;
        try {
            adapter.recognizeDocument("test-key", new byte[] {1, 2, 3}, "test.pdf");
            fail("缺页或截断不能视作成功");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("不完整"));
        }
    }

    /**
     * 验证 OCR 页按页码排序，并拒绝重复页序号。
     */
    @Test
    void ocrOrdersPagesAndRejectsDuplicateIndices() {
        handler.pageMode = 1;
        String text = adapter.recognizeDocument("test-key", new byte[] {1, 2, 3}, "test.pdf");
        assertTrue(text.indexOf("第一页") < text.indexOf("第二页"));
        handler.pageMode = 2;
        try { adapter.recognizeDocument("test-key", new byte[] {1, 2, 3}, "test.pdf"); fail("重复页码必须失败"); }
        catch (IllegalStateException expected) { assertTrue(expected.getMessage().contains("序号")); }
    }

    /**
     * 处理wav相关数据，并返回处理结果。
     * @return 返回本次处理得到的wav对象或结果。
     */
    private static byte[] wav() {
        byte[] audio = new byte[46];
        ByteBuffer data = ByteBuffer.wrap(audio).order(ByteOrder.LITTLE_ENDIAN);
        data.put("RIFF".getBytes(StandardCharsets.US_ASCII))
                .putInt(38)
                .put("WAVE".getBytes(StandardCharsets.US_ASCII));
        return audio;
    }

    /**
     * 后端数据或处理对象，负责承载Handler相关信息。
     */
    private static class Handler implements HttpHandler {
        String body;
        String contentType;
        String authorization;
        boolean truncated;
        int pageMode;

        /**
         * 执行Handler操作处理并返回相应结果。
         * @param exchange 本次处理使用的exchange对象。
         * @throws IOException 文件或流读写失败时抛出。
         */
        public void handle(HttpExchange exchange) throws IOException {
            body =
                    new String(
                            exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            String path = exchange.getRequestURI().getPath();
            byte[] result;
            if (path.endsWith("/asr"))
                result =
                        "{\"request_id\":\"x\",\"text\":\"测试语音\",\"duration_ms\":1000}"
                                .getBytes(StandardCharsets.UTF_8);
            else if (path.endsWith("/ocr") && pageMode > 0)
                result = ("{\"page_count\":2,\"pages\":[{\"index\":" + (pageMode == 2 ? 0 : 1)
                        + ",\"text\":\"第二页\",\"finish_reason\":\"stop\"},{\"index\":0,\"text\":\"第一页\",\"finish_reason\":\"stop\"}]}")
                        .getBytes(StandardCharsets.UTF_8);
            else if (path.endsWith("/ocr"))
                result =
                        ("  \n{\"page_count\":1,\"pages\":[{\"index\":0,\"text\":\"<｜ref｜>正文<｜/ref｜><｜box｜>[[1,2,3,4]]<｜/box｜>识别文本\",\"finish_reason\":\""
                                        + (truncated ? "length" : "stop")
                                        + "\"}]}")
                                .getBytes(StandardCharsets.UTF_8);
            else {
                result = wav();
                if (truncated)
                    ByteBuffer.wrap(result, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(500);
            }
            exchange.sendResponseHeaders(200, result.length);
            exchange.getResponseBody().write(result);
            exchange.close();
        }
    }
}
