package com.aic4j.controller.graph;

import com.aic4j.service.GraphService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 图运行和检查点查询入口。 */
@RestController
@RequestMapping("/api/graph")
public class GraphController {
    private final GraphService service;

    public GraphController(GraphService service) {
        this.service = service;
    }

    public record ChatRequest(
            Long agentId,
            String userKey,
            String userId,
            String sessionId,
            String message,
            Map<String, String> memoryEntities,
            String skillCode,
            Map<String, Object> skillInput,
            Boolean confirmTools) {}

    /** 启动一次普通对话并返回图节点处理结果。 */
    @PostMapping("/chat")
    public Map<String, Object> chat(@RequestBody ChatRequest request) {
        if (request.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return service.chatWithSkill(
                request.agentId(),
                identity(request.userId(), request.userKey()),
                request.sessionId(),
                request.message(),
                request.memoryEntities(), request.skillCode(), request.skillInput(), Boolean.TRUE.equals(request.confirmTools()));
    }

    /** 读取当前智能体、用户和会话对应的 Redis 检查点历史。 */
    @GetMapping("/history")
    public List<Map<String, Object>> history(
            @RequestParam long agentId,
            @RequestParam String userKey,
            @RequestParam String sessionId) {
        return service.history(agentId, userKey, sessionId);
    }

    /** 清理指定用户会话的图状态检查点。 */
    @DeleteMapping("/history")
    public void clearHistory(
            @RequestParam long agentId,
            @RequestParam String userKey,
            @RequestParam String sessionId) {
        service.clearHistory(agentId, userKey, sessionId);
    }

    private String identity(String userId, String userKey) {
        if (userId != null
                && !userId.isBlank()
                && userKey != null
                && !userKey.isBlank()
                && !userId.equals(userKey))
            throw new IllegalArgumentException("userId 与 userKey 必须一致");
        return userId != null && !userId.isBlank() ? userId : userKey;
    }
}
