package com.aic4j.service.impl.skill;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.model.ModelCallContext;
import com.aic4j.service.GraphService;
import com.aic4j.service.SkillEvaluationService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** 测试结果只记录事实指标；无期望文本时交由人工评估。 */
@Service
public class SkillEvaluationServiceImpl implements SkillEvaluationService {
    private final SkillMapper skills;
    private final SkillTestCaseMapper cases;
    private final AgentSkillMapper bindings;
    private final SkillEvaluationMapper evaluations;
    private final GraphService graph;
    private final ObjectMapper json;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param skills 技能库基础信息表，按租户保存可复用技能对应的数据访问接口。
     * @param cases 技能测试用例表，供调试和回归评估使用对应的数据访问接口。
     * @param bindings 智能体技能挂载表，控制技能版本、触发方式和优先级对应的数据访问接口。
     * @param evaluations 技能测试评估记录表，保存用例、版本、结果和耗时对应的数据访问接口。
     * @param graph LangGraph4j 图对象。
     * @param json 处理 JSON 序列化和解析的工具。
     */
    public SkillEvaluationServiceImpl(SkillMapper skills, SkillTestCaseMapper cases, AgentSkillMapper bindings,
            SkillEvaluationMapper evaluations, GraphService graph, ObjectMapper json) {
        this.skills = skills; this.cases = cases; this.bindings = bindings; this.evaluations = evaluations; this.graph = graph; this.json = json;
    }

    /**
     * 执行当前操作并返回处理结果。
     * @param skillId 技能标识。
     * @param caseId 调试用例标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    public Map<String, Object> run(long skillId, long caseId, JsonNode body) {
        Skill skill = skills.selectById(skillId); SkillTestCase test = cases.selectById(caseId);
        if (skill == null || test == null || !test.skillId.equals(skillId)) throw new IllegalArgumentException("技能或测试用例不存在");
        if (body == null || !body.path("agentId").canConvertToLong() || body.path("agentId").asLong() <= 0)
            throw new IllegalArgumentException("请选择智能体");
        long agentId = body.path("agentId").asLong();
        AgentSkill binding = bindings.selectOne(new QueryWrapper<AgentSkill>().eq("agent_id", agentId).eq("skill_id", skillId).eq("enabled", true));
        if (binding == null) throw new IllegalArgumentException("智能体尚未挂载该技能");
        String userId = body.path("userId").asText("");
        if (userId.isBlank() || userId.length() > 120) throw new IllegalArgumentException("实体 ID 无效");
        JsonNode input = body.path("skillInput");
        if (!input.isMissingNode() && !input.isNull() && (!input.isObject() || input.toString().length() > 32000))
            throw new IllegalArgumentException("技能输入参数格式无效");
        Map<String, Object> values = input.isObject() ? json.convertValue(input, Map.class) : Map.of();
        SkillEvaluation evaluation = new SkillEvaluation(); evaluation.skillId = skillId; evaluation.versionId = binding.versionId;
        evaluation.caseId = caseId; evaluation.agentId = agentId; evaluation.status = "RUNNING"; evaluation.createdAt = LocalDateTime.now();
        evaluations.insert(evaluation); long started = System.nanoTime();
        try (ModelCallContext context = ModelCallContext.open(null, null, null, false)) {
            // 评测输入不属于正式对话。工具和脚本只走模拟路径，也不能产生长期记忆。
            Map<String, Object> result = graph.run(new com.aic4j.service.GraphTurn(agentId, userId,
                    UUID.randomUUID().toString(), test.inputText, Map.of(), userId, Map.of(), Map.of(), null,
                    false, 0L, skill.code, null, values, null, null, true));
            String answer = String.valueOf(result.get("response"));
            evaluation.status = test.expectedText.isBlank() ? "MANUAL" : answer.contains(test.expectedText) ? "PASS" : "FAIL";
            recordUsage(evaluation, context.usage());
            return Map.of("evaluationId", evaluation.id, "status", evaluation.status, "result", result);
        } catch (RuntimeException error) {
            evaluation.status = "ERROR"; throw error;
        } finally {
            evaluation.elapsedMs = (System.nanoTime() - started) / 1000000;
            evaluation.completedAt = LocalDateTime.now(); evaluations.updateById(evaluation);
        }
    }

    /**
     * 查询当前组件管理的数据列表。
     * @param skillId 技能标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    public Map<String, Object> list(long skillId) {
        if (skills.selectById(skillId) == null) throw new IllegalArgumentException("技能不存在");
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>(); int passed = 0, judged = 0;
        for (SkillEvaluation item : evaluations.selectList(new QueryWrapper<SkillEvaluation>().eq("skill_id", skillId).orderByDesc("id").last("LIMIT 200"))) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("caseId", item.caseId);
            row.put("agentId", item.agentId); row.put("versionId", item.versionId); row.put("status", item.status);
            row.put("elapsedMs", item.elapsedMs); row.put("inputTokens", item.inputTokens); row.put("outputTokens", item.outputTokens);
            row.put("createdAt", item.createdAt); rows.add(row);
            if ("PASS".equals(item.status) || "FAIL".equals(item.status)) { judged++; if ("PASS".equals(item.status)) passed++; }
        }
        return Map.of("items", rows, "passed", passed, "judged", judged, "scope", "最近 200 次");
    }

    /**
     * 执行用量处理并返回相应结果。
     * @param evaluation 本次处理使用的evaluation对象。
     * @param usage 模型用量统计。
     */
    private void recordUsage(SkillEvaluation evaluation, Map<String, Object> usage) {
        Object raw = usage.get("models"); if (!(raw instanceof List<?>) || ((List<?>) raw).isEmpty()) return;
        long input = 0, output = 0;
        for (Object value : (List<?>) raw) if (value instanceof Map<?, ?>) {
            Object in = ((Map<?, ?>) value).get("input_tokens"), out = ((Map<?, ?>) value).get("output_tokens");
            if (in instanceof Number) input += ((Number) in).longValue();
            if (out instanceof Number) output += ((Number) out).longValue();
        }
        evaluation.inputTokens = input; evaluation.outputTokens = output;
    }
}
