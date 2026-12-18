package com.aic4j.controller.open;

import com.aic4j.service.AccessKeyService;
import com.aic4j.service.GraphService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 第三方通过独立令牌访问指定智能体。 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenChatController {
    private final AccessKeyService keys;
    private final GraphService graph;

    public OpenChatController(AccessKeyService keys, GraphService graph) {
        this.keys = keys;
        this.graph = graph;
    }

    public record ChatRequest(
            Long agentId,
            String userKey,
            String userId,
            String sessionId,
            String message,
            Map<String, String> memoryEntities) {}

    /** 校验接入凭据后调用指定智能体完成对话。 */
    @PostMapping("/chat")
    public Map<String, Object> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody ChatRequest input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        keys.authenticate(authorization, input.agentId());
        if (input.userId() != null
                && !input.userId().isBlank()
                && input.userKey() != null
                && !input.userKey().isBlank()
                && !input.userId().equals(input.userKey()))
            throw new IllegalArgumentException("userId 与 userKey 必须一致");
        String userId =
                input.userId() != null && !input.userId().isBlank()
                        ? input.userId()
                        : input.userKey();
        return graph.chat(
                input.agentId(),
                userId,
                input.sessionId(),
                input.message(),
                input.memoryEntities());
    }
}
