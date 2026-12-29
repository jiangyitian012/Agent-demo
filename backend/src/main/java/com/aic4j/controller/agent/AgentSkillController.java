package com.aic4j.controller.agent;

import com.aic4j.service.SkillService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 智能体可用技能和固定版本的挂载入口。 */
@RestController
@RequestMapping("/api/agents/{agentId}/skills")
public class AgentSkillController {
    private final SkillService service;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 技能、版本、资源和授权管理服务。
     */
    public AgentSkillController(SkillService service) { this.service = service; }
    /**
     * 查询当前组件管理的数据列表。
     * 接口映射：GET /api/agents/{agentId}/skills。该入口将请求参数交给 service.bindings() 处理。
     *
     * @param agentId 智能体标识。
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping public List<Map<String, Object>> list(@PathVariable long agentId) { return service.bindings(agentId); }
    /**
     * 创建或保存智能体技能控制器操作，并返回操作结果。
     * 接口映射：POST /api/agents/{agentId}/skills。该入口将请求参数交给 service.saveBinding() 处理。
     *
     * @param agentId 智能体标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping public Map<String, Object> create(@PathVariable long agentId, @RequestBody JsonNode body) { return service.saveBinding(agentId, null, body); }
    /**
     * 更新智能体技能控制器操作并返回处理结果。
     * 接口映射：PUT /api/agents/{agentId}/skills/{id}。该入口将请求参数交给 service.saveBinding() 处理。
     *
     * @param agentId 智能体标识。
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long agentId, @PathVariable long id, @RequestBody JsonNode body) { return service.saveBinding(agentId, id, body); }
    /**
     * 删除或清理智能体技能控制器操作。
     * 接口映射：DELETE /api/agents/{agentId}/skills/{id}。该入口将请求参数交给 service.deleteBinding() 处理。
     *
     * @param agentId 智能体标识。
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}") public void delete(@PathVariable long agentId, @PathVariable long id) { service.deleteBinding(agentId, id); }
}
