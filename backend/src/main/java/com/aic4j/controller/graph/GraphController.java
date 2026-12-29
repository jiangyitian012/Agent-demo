package com.aic4j.controller.graph;

import com.aic4j.service.GraphService;
import com.aic4j.service.GraphTurn;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 图运行和检查点查询入口。 */
@RestController
@RequestMapping("/api/graph")
public class GraphController {
    private final GraphService service;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service LangGraph4j 图对话和调试服务。
     */
    public GraphController(GraphService service) {
        this.service = service;
    }

    /**
     * 对话请求参数。
     */
    public record ChatRequest(
            Long agentId,
            String userKey,
            String userId,
            String sessionId,
            String message,
            Map<String, String> memoryEntities,
            String skillCode,
            Map<String, Object> skillInput,
            Boolean confirmTools,
            List<String> confirmedToolIds, String requestId) {}

    /** 启动一次普通对话并返回图节点处理结果。
     * 接口映射：POST /api/graph/chat。
     *
     * @param request 当前 HTTP 请求。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/chat")
    public Map<String, Object> chat(@RequestBody ChatRequest request) {
        if (request.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        String user = identity(request.userId(), request.userKey());
        return service.run(new GraphTurn(request.agentId(), user, request.sessionId(), request.message(),
                request.memoryEntities(), user, Map.of(), Map.of(), null, false, 0L, request.skillCode(),
                null, request.skillInput(), request.requestId(), null, false));
    }

    /** 操作凭证只对同一主体和同一版本的确认页面有效，查看待办无需携带凭证。 */
    public record Approval(long agentId, String userId, String sessionId, Map<String, String> memoryEntities,
            String checkpointId, String token, Boolean approved) {}

    /** 刷新页面后按已登录账号、会话和实体绑定找回原待办。 */
    @PostMapping("/pending")
    public Map<String, Object> pending(@RequestBody Approval body) { return decide(body, null); }

    /** 处理明确的批准或撤销，拒绝把缺省值理解成同意。 */
    @PostMapping("/confirm")
    public Map<String, Object> confirm(@RequestBody Approval body) {
        if (body.approved() == null) throw new IllegalArgumentException("请选择确认或取消");
        return decide(body, body.approved());
    }

    /** 控制器只传递决策，不从前端接受任何覆盖工具目标或参数的字段。 */
    private Map<String, Object> decide(Approval body, Boolean decision) {
        return service.run(new GraphTurn(body.agentId(), body.userId(), body.sessionId(), null, body.memoryEntities(),
                body.userId(), Map.of(), Map.of(), null, false, 0, null, null, null, null,
                new GraphTurn.Decision(body.checkpointId(), body.token(), decision), false));
    }

    /** 读取当前智能体、用户和会话对应的 Redis 检查点历史。
     * 接口映射：GET /api/graph/history。该入口将请求参数交给 service.history() 处理。
     *
     * @param agentId 智能体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @param sessionId 对话会话标识。
     * @return 返回查询得到的历史列表。
     */
    @GetMapping("/history")
    public List<Map<String, Object>> history(
            @RequestParam long agentId,
            @RequestParam String userKey,
            @RequestParam String sessionId) {
        return service.history(agentId, userKey, sessionId);
    }

    /** 清理指定用户会话的图状态检查点。
     * 接口映射：DELETE /api/graph/history。该入口将请求参数交给 service.clearHistory() 处理。
     *
     * @param agentId 智能体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @param sessionId 对话会话标识。
     */
    @DeleteMapping("/history")
    public void clearHistory(
            @RequestParam long agentId,
            @RequestParam String userKey,
            @RequestParam String sessionId) {
        service.clearHistory(agentId, userKey, sessionId);
    }

    /**
     * 处理身份相关数据，并返回处理结果。
     * @param userId 长期记忆实体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @return 返回处理后的身份文本或标识。
     */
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
