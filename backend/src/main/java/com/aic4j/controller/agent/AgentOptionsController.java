package com.aic4j.controller.agent;

import com.aic4j.service.AgentOptionsService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 智能体的会话历史和语音能力配置。 */
@RestController
@RequestMapping("/api/agents/{id}/options")
public class AgentOptionsController {
    private final AgentOptionsService service;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 智能体运行选项管理服务。
     */
    public AgentOptionsController(AgentOptionsService service) {
        this.service = service;
    }

    /** 读取智能体的对话与语音选项。
     * 接口映射：GET /api/agents/{id}/options。该入口将请求参数交给 service.get() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @GetMapping
    public Map<String, Object> get(@PathVariable long id) {
        return service.get(id);
    }

    /** 保存智能体的对话与语音选项。
     * 接口映射：PUT /api/agents/{id}/options。该入口将请求参数交给 service.save() 处理。
     *
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping
    public Map<String, Object> save(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 保存智能体工作区中的能力配置。
     * 接口映射：PUT /api/agents/{id}/options/workspace。该入口将请求参数交给 service.saveWorkspace() 处理。
     *
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/workspace")
    public Map<String, Object> saveWorkspace(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveWorkspace(id, body);
    }
}
