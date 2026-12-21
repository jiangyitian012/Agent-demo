package com.aic4j.controller.open;

import com.aic4j.service.SkillService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 管理指定第三方接入凭据可以调用的技能。 */
@RestController
@RequestMapping("/api/access-keys/{accessKeyId}/skills")
public class AccessSkillScopeController {
    private final SkillService service;
    public AccessSkillScopeController(SkillService service) { this.service = service; }
    @GetMapping public List<Map<String, Object>> list(@PathVariable long accessKeyId) { return service.accessSkills(accessKeyId); }
    @PutMapping public void update(@PathVariable long accessKeyId, @RequestBody JsonNode body) { service.setAccessSkills(accessKeyId, body); }
}
