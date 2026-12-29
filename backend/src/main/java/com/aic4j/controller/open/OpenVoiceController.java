package com.aic4j.controller.open;

import com.aic4j.service.UserTokenService;
import com.aic4j.service.AgentOptionsService;
import com.aic4j.service.ToolModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 第三方使用智能体凭据调用该智能体已绑定的语音能力。 */
@RestController
@RequestMapping("/api/open/v1/agents/{agentId}/voice")
public class OpenVoiceController {
    private final UserTokenService tokens;
    private final AgentOptionsService options;
    private final ToolModelService tools;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param tokens 第三方用户令牌管理与认证服务。
     * @param options 智能体运行选项管理服务。
     * @param tools 语音和文档识别等工具模型服务。
     */
    public OpenVoiceController(
            UserTokenService tokens, AgentOptionsService options, ToolModelService tools) {
        this.tokens = tokens;
        this.options = options;
        this.tools = tools;
    }

    /** 校验接入凭据后调用语音识别服务。
     * 接口映射：POST /api/open/v1/agents/{agentId}/voice/asr。
     *
     * @param agentId 智能体标识。
     * @param auth auth文本值。
     * @param file 待处理的文件。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/asr")
    public Map<String, Object> asr(
            @PathVariable long agentId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestPart("file") MultipartFile file) {
        tokens.authenticate(auth, agentId);
        Map<String, Object> config = enabled(agentId);
        try {
            return tools.asr(
                    ((Number) config.get("asrConfigId")).longValue(),
                    file.getBytes(),
                    file.getOriginalFilename());
        } catch (IOException error) {
            throw new IllegalArgumentException("无法读取录音");
        }
    }

    /** 校验接入凭据后调用语音合成服务。
     * 接口映射：POST /api/open/v1/agents/{agentId}/voice/tts。
     *
     * @param agentId 智能体标识。
     * @param auth auth文本值。
     * @param body 当前请求 JSON 数据。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @PostMapping(value = "/tts", produces = "audio/wav")
    public ResponseEntity<byte[]> tts(
            @PathVariable long agentId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode body) {
        tokens.authenticate(auth, agentId);
        Map<String, Object> config = enabled(agentId);
        byte[] result =
                tools.tts(
                        ((Number) config.get("ttsConfigId")).longValue(),
                        body.path("text").asText(""),
                        String.valueOf(config.get("voiceId")));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav")).body(result);
    }

    /**
     * 判断打开语音控制器操作是否满足当前处理条件。
     * @param agentId 智能体标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    private Map<String, Object> enabled(long agentId) {
        Map<String, Object> config = options.get(agentId);
        if (!"CASCADE".equals(config.get("voiceMode"))
                || !(config.get("asrConfigId") instanceof Number)
                || !(config.get("ttsConfigId") instanceof Number))
            throw new IllegalArgumentException("该智能体尚未启用三段式语音");
        return config;
    }
}
