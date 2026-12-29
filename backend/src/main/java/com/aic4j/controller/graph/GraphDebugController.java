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

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service LangGraph4j 图对话和调试服务。
     */
    public GraphDebugController(GraphService service) {
        this.service = service;
    }

    /**
     * 图调试启动请求参数。
     */
    public record StartRequest(
            Long agentId, String userId, String message, Map<String, String> memoryEntities) {}

    /**
     * 图调试单步请求参数。
     */
    public record StepRequest(String checkpointId) {}

    /** 创建独立调试运行，并在第一个图节点前暂停。
     * 接口映射：POST /api/graph/debug。
     *
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping
    public Map<String, Object> start(@RequestBody StartRequest input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return service.startDebug(
                input.agentId(), input.userId(), input.message(), input.memoryEntities());
    }

    /** 读取调试运行的当前节点、检查点和节点处理详情。
     * 接口映射：GET /api/graph/debug/{runId}。该入口将请求参数交给 service.debugState() 处理。
     *
     * @param runId 运行记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @GetMapping("/{runId}")
    public Map<String, Object> state(@PathVariable String runId) {
        return service.debugState(runId);
    }

    /** 从当前检查点继续执行，直到下一个断点。
     * 接口映射：POST /api/graph/debug/{runId}/step。该入口将请求参数交给 service.debugStep() 处理。
     *
     * @param runId 运行记录标识。
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/{runId}/step")
    public Map<String, Object> step(@PathVariable String runId, @RequestBody StepRequest input) {
        return service.debugStep(runId, input.checkpointId());
    }

    /** 停止调试运行并清理本次运行的检查点。
     * 接口映射：DELETE /api/graph/debug/{runId}。该入口将请求参数交给 service.stopDebug() 处理。
     *
     * @param runId 运行记录标识。
     */
    @DeleteMapping("/{runId}")
    public void stop(@PathVariable String runId) {
        service.stopDebug(runId);
    }
}
