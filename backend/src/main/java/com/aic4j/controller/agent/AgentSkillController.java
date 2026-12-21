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
    public AgentSkillController(SkillService service) { this.service = service; }
    @GetMapping public List<Map<String, Object>> list(@PathVariable long agentId) { return service.bindings(agentId); }
    @PostMapping public Map<String, Object> create(@PathVariable long agentId, @RequestBody JsonNode body) { return service.saveBinding(agentId, null, body); }
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long agentId, @PathVariable long id, @RequestBody JsonNode body) { return service.saveBinding(agentId, id, body); }
    @DeleteMapping("/{id}") public void delete(@PathVariable long agentId, @PathVariable long id) { service.deleteBinding(agentId, id); }
}
