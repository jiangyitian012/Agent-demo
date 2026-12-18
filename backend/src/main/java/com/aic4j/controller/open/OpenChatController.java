package com.aic4j.controller.open;

import com.aic4j.service.AccessKeyService;
import com.aic4j.service.GraphService;
import com.aic4j.service.ExternalSubjectService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 第三方通过独立令牌访问指定智能体。 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenChatController {
    private final AccessKeyService keys;
    private final GraphService graph;
    private final ExternalSubjectService subjects;

    public OpenChatController(AccessKeyService keys, GraphService graph, ExternalSubjectService subjects) {
        this.keys = keys;
        this.graph = graph;
        this.subjects = subjects;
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
        long scopeId = keys.authenticate(authorization, input.agentId());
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
        String scopedUserId = subjects.scoped(scopeId, userId);
        Map<String, String> entities = new LinkedHashMap<String, String>();
        if (input.memoryEntities() != null) {
            if (input.memoryEntities().size() > 30) throw new IllegalArgumentException("记忆实体字段不能超过 30 个");
            for (Map.Entry<String, String> entry : input.memoryEntities().entrySet()) {
                if (entry.getKey() == null || !entry.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}"))
                    throw new IllegalArgumentException("记忆实体字段格式无效");
                entities.put(entry.getKey(), subjects.scoped(scopeId, entry.getValue()));
            }
        }
        return graph.chatExternal(
                input.agentId(),
                scopedUserId,
                input.sessionId(),
                input.message(),
                entities,
                userId.trim());
    }
}
