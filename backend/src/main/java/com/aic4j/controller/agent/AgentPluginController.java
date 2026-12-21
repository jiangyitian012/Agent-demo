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
    public AgentPluginController(AgentPluginService service) { this.service = service; }
    @GetMapping public List<Map<String, Object>> list(@PathVariable long agentId) { return service.list(agentId); }
    @PostMapping public Map<String, Object> create(@PathVariable long agentId, @RequestBody JsonNode body) {
        return service.save(agentId, null, body);
    }
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long agentId, @PathVariable long id, @RequestBody JsonNode body) {
        return service.save(agentId, id, body);
    }
    @DeleteMapping("/{id}") public void delete(@PathVariable long agentId, @PathVariable long id) { service.delete(agentId, id); }
}
