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

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void asrUsesFileMultipartAndParsesText() {
        Map<String, Object> result = adapter.recognizeSpeech("test-key", wav(), "voice.wav");
        assertEquals("测试语音", result.get("text"));
        assertEquals(1000L, result.get("durationMs"));
        assertTrue(handler.contentType.startsWith("multipart/form-data; boundary="));
        assertTrue(handler.body.contains("name=\"file\""));
        assertEquals("Bearer test-key", handler.authorization);
    }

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

    private static byte[] wav() {
        byte[] audio = new byte[46];
        ByteBuffer data = ByteBuffer.wrap(audio).order(ByteOrder.LITTLE_ENDIAN);
        data.put("RIFF".getBytes(StandardCharsets.US_ASCII))
                .putInt(38)
                .put("WAVE".getBytes(StandardCharsets.US_ASCII));
        return audio;
    }

    private static class Handler implements HttpHandler {
        String body;
        String contentType;
        String authorization;
        boolean truncated;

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
