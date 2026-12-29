package com.aic4j.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 观察已取得的证据，决定继续生成、仅补查一次缺失的只读资源，或请用户补充信息。
 * <p>该节点不调用模型，不重新启动技能和工具。补查只会回到 Context，DST 的轮次保持不变。
 */
@Component
public class ObservationNode implements NodeAction<AgentState> {
    /**
     * 逐项核对知识、记忆、表格和依赖资料。没有匹配与服务失败分别处理，
     * 用户指定的目标资料无法确定时优先澄清，不允许转成更宽的检索范围。
     *
     * @param state 当前资源计划、检索状态以及可能存在的本轮补查记录
     * @return observeRoute 供条件边消费，observation 保存判断依据，澄清分支另含 clarification
     */
    public Map<String, Object> apply(AgentState state) {
        Map<?, ?> plan = map(state.data().get("dpl"));
        Map<?, ?> retrieval = map(state.data().get("retrieval"));
        Map<?, ?> before = map(state.data().get("observation"));
        int count = before.get("retryCount") instanceof Number number && number.intValue() > 0 ? 1 : 0;
        boolean needsKnowledge = Boolean.TRUE.equals(plan.get("useKnowledge"));
        boolean needsMemory = Boolean.TRUE.equals(plan.get("useMemory"));
        boolean missingKnowledge = needsKnowledge && !"HIT".equals(retrieval.get("knowledgeStatus"));
        boolean missingMemory = needsMemory && (!"READ".equals(retrieval.get("memoryStatus"))
                || !(state.data().get("memories") instanceof List<?> items) || items.isEmpty());
        List<String> missing = new ArrayList<String>();
        if (missingKnowledge) missing.add("knowledge");
        if (missingMemory) missing.add("memory");

        // 只有用户明确指定的资料才可用于依赖查询。即使其余分支正常，也不能跳过这个前提。
        if ("MEMORY_FIRST".equals(plan.get("dependency"))
                && !"RESOLVED".equals(retrieval.get("documentResolution"))) {
            String reason = "AMBIGUOUS".equals(retrieval.get("documentResolution"))
                    ? "找到多份可能的资料，请提供准确的书名或文档名。"
                    : "暂时无法确认你指的是哪份资料，请补充书名或文档名。";
            return decision("CLARIFY", "NEEDS_DOCUMENT", reason, count, missing, "", "");
        }
        if (Boolean.TRUE.equals(retrieval.get("queryRestricted")))
            return decision("CLARIFY", "NEEDS_TOPIC", "请单独提供需要查询的知识主题或章节，无需包含个人信息。",
                    count, missing, "", "");
        if ("UNAVAILABLE".equals(retrieval.get("tableStatus")))
            return decision("CLARIFY", "NEEDS_TABLE", "无法确定完整的统计范围，请明确表名和字段。", count, missing, "", "");
        if (missingMemory && "MISSING_ENTITY_ID".equals(retrieval.get("memoryStatus")))
            return decision("CLARIFY", "MISSING_ENTITY_ID", "当前会话缺少记忆主体标识，请检查接入配置后重试。",
                    count, missing, "", "");
        if (missing.isEmpty())
            return decision("CONTINUE", "READY", "计划所需的检索结果已取得", count, missing, "", "");

        // 仅未命中可以补查。超时、权限不足或服务故障不通过扩大查询范围来规避。
        if (count == 0 && !"MEMORY_FIRST".equals(plan.get("dependency"))) {
            String branch = missingKnowledge && "NO_HIT".equals(retrieval.get("knowledgeStatus"))
                    ? "knowledge" : missingMemory && "NO_HIT".equals(retrieval.get("memoryStatus")) ? "memory" : "";
            if (!branch.isEmpty()) {
                String next = replacement(state, retrieval, branch, needsMemory && needsKnowledge);
                if (!next.isBlank())
                    return decision("RETRY", "RETRY_READ", "只补查本轮未命中的资源，保留已取得的结果",
                            1, missing, branch, next);
            }
        }
        if ((missingKnowledge && Boolean.TRUE.equals(plan.get("knowledgeRequired")))
                || (missingMemory && Boolean.TRUE.equals(plan.get("memoryRequired"))))
            return decision("CLARIFY", "REQUIRED_MISSING", "技能要求的资料或个人信息不足，请补充后再继续。",
                    count, missing, "", "");
        if (missingKnowledge && "RESOLVED".equals(retrieval.get("documentResolution")))
            return decision("CLARIFY", "MISSING_SECTION", "已定位资料，但暂未核实相关内容，请提供具体章节或关键词。",
                    count, missing, "", "");
        return decision("CONTINUE", "PARTIAL", "仅使用已取得的依据，缺失部分需明确说明", count, missing, "", "");
    }

    /**
     * 知识补查只接受已检查的主题、章节或无明显个人信息的独立问题，混合任务禁止使用整句。
     * 提交前检查本轮已尝试过的检索词，禁止用同样的查询重复收费。
     *
     * @param state 原始输入和 NLU 抽取的实体
     * @param retrieval 已执行查询及命中状态
     * @param branch 未命中的分支
     * @param mixed 本轮是否同时包含个人记忆与资料
     * @return 可执行的替代检索词，无合适策略时为空
     */
    private String replacement(AgentState state, Map<?, ?> retrieval, String branch, boolean mixed) {
        if (mixed && "memory".equals(branch)) return "";
        String query = "knowledge".equals(branch) ? DplNode.knowledgeQuery(state, "", !mixed)
                : state.<String>value("message").orElse("").strip();
        if (query.isEmpty() || query.length() > 2000) return "";
        String comparable = comparableQuery(query);
        if (comparable.isBlank()) return "";
        if (retrieval.get(branch + "Attempts") instanceof List<?> attempts)
            for (Object attempt : attempts)
                if (comparable.equalsIgnoreCase(comparableQuery(String.valueOf(map(attempt).get("query"))))) return "";
        return query;
    }

    /**
     * 仅用于判重，避免改写只删除句末问号时重复调用向量模型，保留正文里的数字、符号与空格。
     *
     * @param query 原问或已查询过的检索词
     * @return 去除外围空白和句末提问标点的值
     */
    private String comparableQuery(String query) {
        return query.strip().replaceFirst("[?？!！。]+$", "").strip();
    }

    /**
     * 写出下一步决策和审计字段。正常返回时主动清空重试与澄清参数，以免后续检查点误执行。
     *
     * @param route RETRY、CLARIFY 或 CONTINUE
     * @param status 细分状态，供前端定位降级原因
     * @param reason 对用户或调试人员可读的说明
     * @param count 本轮是否已经使用唯一的补查额度
     * @param missing 尚未命中的资源
     * @param branch 获准补查的单个只读分支
     * @param query 只用于补查的替代查询
     * @return 写入 LangGraph4j 的局部更新
     */
    private Map<String, Object> decision(String route, String status, String reason, int count,
            List<String> missing, String branch, String query) {
        Map<String, Object> observation = new LinkedHashMap<String, Object>();
        observation.put("route", route);
        observation.put("status", status);
        observation.put("reason", reason);
        observation.put("retryCount", count);
        observation.put("missing", missing);
        if (!branch.isEmpty()) {
            observation.put("retryBranch", branch);
            observation.put("retryQuery", query);
        }
        return Map.of("observation", observation, "observeRoute", route,
                "clarification", "CLARIFY".equals(route) ? reason : "", "retryBranch", branch);
    }

    /**
     * 容忍旧检查点缺少观察字段，缺失内容不构成授权。
     * @param value 共享状态读取的任意值
     * @return 已有映射或空映射
     */
    private Map<?, ?> map(Object value) {
        return value instanceof Map<?, ?> fields ? fields : Map.of();
    }
}
