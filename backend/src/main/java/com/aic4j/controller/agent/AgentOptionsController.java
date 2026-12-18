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

    public AgentOptionsController(AgentOptionsService service) {
        this.service = service;
    }

    /** 读取智能体的对话与语音选项。 */
    @GetMapping
    public Map<String, Object> get(@PathVariable long id) {
        return service.get(id);
    }

    /** 保存智能体的对话与语音选项。 */
    @PutMapping
    public Map<String, Object> save(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 保存智能体工作区中的能力配置。 */
    @PutMapping("/workspace")
    public Map<String, Object> saveWorkspace(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveWorkspace(id, body);
    }
}
