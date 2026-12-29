package com.aic4j.controller.agent;

import com.aic4j.service.AgentPluginService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 智能体自定义工具挂载管理。 */
@RestController
@RequestMapping("/api/agents/{agentId}/plugins")
public class AgentPluginController {
    private final AgentPluginService service;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 智能体外部工具配置与调用服务。
     */
    public AgentPluginController(AgentPluginService service) { this.service = service; }
    /**
     * 查询当前组件管理的数据列表。
     * 接口映射：GET /api/agents/{agentId}/plugins。该入口将请求参数交给 service.list() 处理。
     *
     * @param agentId 智能体标识。
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping public List<Map<String, Object>> list(@PathVariable long agentId) { return service.list(agentId); }
    /**
     * 创建或保存智能体插件控制器操作，并返回操作结果。
     * 接口映射：POST /api/agents/{agentId}/plugins。该入口将请求参数交给 service.save() 处理。
     *
     * @param agentId 智能体标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping public Map<String, Object> create(@PathVariable long agentId, @RequestBody JsonNode body) {
        return service.save(agentId, null, body);
    }
    /**
     * 更新智能体插件控制器操作并返回处理结果。
     * 接口映射：PUT /api/agents/{agentId}/plugins/{id}。该入口将请求参数交给 service.save() 处理。
     *
     * @param agentId 智能体标识。
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long agentId, @PathVariable long id, @RequestBody JsonNode body) {
        return service.save(agentId, id, body);
    }
    /**
     * 删除或清理智能体插件控制器操作。
     * 接口映射：DELETE /api/agents/{agentId}/plugins/{id}。该入口将请求参数交给 service.delete() 处理。
     *
     * @param agentId 智能体标识。
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}") public void delete(@PathVariable long agentId, @PathVariable long id) { service.delete(agentId, id); }
}
