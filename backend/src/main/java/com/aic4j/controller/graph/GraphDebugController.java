package com.aic4j.controller.graph;

import com.aic4j.service.GraphService;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 可视化调试只暴露图节点暂停、读取、单步与结束接口。 */
@RestController
@RequestMapping("/api/graph/debug")
public class GraphDebugController {
    private final GraphService service;

    public GraphDebugController(GraphService service) {
        this.service = service;
    }

    public record StartRequest(
            Long agentId, String userId, String message, Map<String, String> memoryEntities) {}

    public record StepRequest(String checkpointId) {}

    /** 创建独立调试运行，并在第一个图节点前暂停。 */
    @PostMapping
    public Map<String, Object> start(@RequestBody StartRequest input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return service.startDebug(
                input.agentId(), input.userId(), input.message(), input.memoryEntities());
    }

    /** 读取调试运行的当前节点、检查点和节点处理详情。 */
    @GetMapping("/{runId}")
    public Map<String, Object> state(@PathVariable String runId) {
        return service.debugState(runId);
    }

    /** 从当前检查点继续执行，直到下一个断点。 */
    @PostMapping("/{runId}/step")
    public Map<String, Object> step(@PathVariable String runId, @RequestBody StepRequest input) {
        return service.debugStep(runId, input.checkpointId());
    }

    /** 停止调试运行并清理本次运行的检查点。 */
    @DeleteMapping("/{runId}")
    public void stop(@PathVariable String runId) {
        service.stopDebug(runId);
    }
}
