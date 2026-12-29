package com.aic4j.controller.voice;

import com.aic4j.service.ToolModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 本机语音调试：接收浏览器录音并返回识别或 WAV 音频。 */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {
    private final ToolModelService tools;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param tools 语音和文档识别等工具模型服务。
     */
    public VoiceController(ToolModelService tools) {
        this.tools = tools;
    }

    /** 调用已配置的语音识别模型。
     * 接口映射：POST /api/voice/asr。
     *
     * @param configId 配置标识数值。
     * @param file 待处理的文件。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/asr")
    public Map<String, Object> asr(
            @RequestParam long configId, @RequestPart("file") MultipartFile file) {
        try {
            return tools.asr(configId, file.getBytes(), file.getOriginalFilename());
        } catch (IOException error) {
            throw new IllegalArgumentException("无法读取录音");
        }
    }

    /** 调用已配置的语音合成模型。
     * 接口映射：POST /api/voice/tts。
     *
     * @param body 当前请求 JSON 数据。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @PostMapping(value = "/tts", produces = "audio/wav")
    public ResponseEntity<byte[]> tts(@RequestBody JsonNode body) {
        byte[] audio =
                tools.tts(
                        body.path("configId").asLong(),
                        body.path("text").asText(""),
                        body.path("voiceId").asText("stella"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav")).body(audio);
    }
}
