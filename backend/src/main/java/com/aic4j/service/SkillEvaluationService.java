package com.aic4j.service;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
/** 运行技能测试用例并记录可核实的评估指标。 */
public interface SkillEvaluationService {
    Map<String, Object> run(long skillId, long caseId, JsonNode body);
    Map<String, Object> list(long skillId);
}
