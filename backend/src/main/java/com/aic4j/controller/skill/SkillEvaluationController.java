package com.aic4j.controller.skill;
import com.aic4j.service.SkillEvaluationService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
/** 技能评估接口。 */
@RestController
@RequestMapping("/api/skills/{skillId}")
public class SkillEvaluationController {
    private final SkillEvaluationService service;
    public SkillEvaluationController(SkillEvaluationService service) { this.service = service; }
    @GetMapping("/evaluations") public Map<String, Object> list(@PathVariable long skillId) { return service.list(skillId); }
    @PostMapping("/cases/{caseId}/run") public Map<String, Object> run(@PathVariable long skillId, @PathVariable long caseId, @RequestBody JsonNode body) { return service.run(skillId, caseId, body); }
}
