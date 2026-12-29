package com.aic4j.service;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
/** 运行技能测试用例并记录可核实的评估指标。 */
public interface SkillEvaluationService {
    /**
     * 执行当前操作并返回处理结果。
     * @param skillId 技能标识。
     * @param caseId 调试用例标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> run(long skillId, long caseId, JsonNode body);
    /**
     * 查询当前组件管理的数据列表。
     * @param skillId 技能标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> list(long skillId);
}
