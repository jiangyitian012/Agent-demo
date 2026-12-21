package com.aic4j.controller.open;

import com.aic4j.entity.MemoryMount;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.service.UserTokenService;
import com.aic4j.service.GraphService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 第三方通过独立令牌访问指定智能体。 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenChatController {
    private final UserTokenService tokens;
    private final GraphService graph;
    private final MemoryMountMapper mounts;

    public OpenChatController(UserTokenService tokens, GraphService graph, MemoryMountMapper mounts) {
        this.tokens = tokens;
        this.graph = graph;
        this.mounts = mounts;
    }

    public record SkillChoice(String code, String version, Map<String, Object> input, Boolean confirmTools) {}
    public record ChatRequest(
            Long agentId,
            String userKey,
            String userId,
            String sessionId,
            String message,
            Map<String, String> memoryEntities,
            SkillChoice skill) {
        /** 保留旧调用方的构造方式；未指定技能时按自动发现处理。 */
        public ChatRequest(Long agentId, String userKey, String userId, String sessionId, String message,
                Map<String, String> memoryEntities) {
            this(agentId, userKey, userId, sessionId, message, memoryEntities, null);
        }
    }

    /** 校验接入凭据后调用指定智能体完成对话。 */
    @PostMapping("/chat")
    public Map<String, Object> chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody ChatRequest input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        UserTokenService.Identity identity = tokens.authenticate(authorization, input.agentId());
        validateUser(input.userId(), identity.externalId());
        validateUser(input.userKey(), identity.externalId());
        Map<String, String> entities = new LinkedHashMap<String, String>();
        if (input.memoryEntities() != null) {
            if (input.memoryEntities().size() > 30) throw new IllegalArgumentException("记忆实体字段不能超过 30 个");
            for (Map.Entry<String, String> entry : input.memoryEntities().entrySet()) {
                if (entry.getKey() == null || !entry.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}"))
                    throw new IllegalArgumentException("记忆实体字段格式无效");
                validateUser(entry.getValue(), identity.externalId());
                if (entry.getValue() == null || entry.getValue().isBlank()) throw new SecurityException("记忆实体必须与用户令牌一致");
                entities.put(entry.getKey(), identity.subjectId());
            }
        }
        // 自定义实体字段也绑定当前用户，不能用其他人的标识覆盖。
        for (MemoryMount mount : mounts.selectList(new QueryWrapper<MemoryMount>().eq("agent_id", input.agentId())))
            if (mount.entityIdField != null && !mount.entityIdField.isBlank())
                entities.put(mount.entityIdField, identity.subjectId());
        return graph.chatExternal(
                input.agentId(),
                identity.subjectId(),
                input.sessionId(),
                input.message(),
                entities,
                identity.externalId(), identity.accessKeyId(), input.skill() == null ? null : input.skill().code(),
                input.skill() == null ? null : input.skill().version(), input.skill() == null ? null : input.skill().input(),
                input.skill() != null && Boolean.TRUE.equals(input.skill().confirmTools()));
    }

    private void validateUser(String supplied, String expected) {
        if (supplied != null && !supplied.isBlank() && !supplied.equals(expected))
            throw new SecurityException("请求用户与用户令牌不一致");
    }
}
