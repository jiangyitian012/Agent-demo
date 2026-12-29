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
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 技能用例评估服务。
     */
    public SkillEvaluationController(SkillEvaluationService service) { this.service = service; }
    /**
     * 查询当前组件管理的数据列表。
     * 接口映射：GET /api/skills/{skillId}/evaluations。该入口将请求参数交给 service.list() 处理。
     *
     * @param skillId 技能标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @GetMapping("/evaluations") public Map<String, Object> list(@PathVariable long skillId) { return service.list(skillId); }
    /**
     * 执行当前操作并返回处理结果。
     * 接口映射：POST /api/skills/{skillId}/cases/{caseId}/run。该入口将请求参数交给 service.run() 处理。
     *
     * @param skillId 技能标识。
     * @param caseId 调试用例标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/cases/{caseId}/run") public Map<String, Object> run(@PathVariable long skillId, @PathVariable long caseId, @RequestBody JsonNode body) { return service.run(skillId, caseId, body); }
}
