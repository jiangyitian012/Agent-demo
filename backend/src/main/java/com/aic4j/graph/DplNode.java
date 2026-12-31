package com.aic4j.graph;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 对话策略规划节点：把语义规划结果转换为实际可执行的图路由。
 * 节点检查知识库和记忆库是否已绑定，并记录工具确认状态；本身不执行检索和工具调用。
 */
@Component
public class DplNode implements NodeAction<AgentState> {
    private final SemanticRoutePlanner planner;
    /** 只匹配完整的偏好陈述。问句、多分句和要求执行任务的表达继续交给原计划。 */
    private static final Pattern PREFERENCE = Pattern.compile(
            "^我(?:目前|现在|平时|一般|比较|很|不太|不)?(?:喜欢|偏爱|偏好)(?!.*(?:什么|哪|怎么|如何|吗|呢|么|还是|推荐|请|帮|查|告诉|解释|根据|结合|能否|是否))"
            + "[^，,。.!！?？；;：:\\n]{1,60}[。.!！]?$");
    /** “刚才”“上一句”明确要求复述短期对话，不能将跨会话个人问题一并拦截。 */
    private static final Pattern REPEAT_PREFERENCE = Pattern.compile(
            "^(?:我)?(?:刚才|刚刚|上一句|上一轮)(?:我)?(?:说过?|提到)(?:自己|我)?(?:不太|不)?(?:喜欢|偏爱|偏好)"
            + "(?:什么|哪种|哪些)(?:口味|味道|风格|颜色|语言|食物|饮料|茶|菜|东西)?[?？。]?$");
    /** 上次提到的那本书、之前说过的文档等必须先确定来源，不能只凭模型选择独立检索。 */
    private static final Pattern PRIOR_DOCUMENT = Pattern.compile(
            "(?is)(?:上次|上回|以前|之前|刚才|曾经|先前|前面|上文).{0,50}?"
            + "(?:那本书|那本教材|那份(?:文档|资料|报告)|那篇(?:文章|论文)|(?:提到|提过|说过|读过|看过)的(?:书|文档|资料|报告|论文))"
            + "|(?:那本书|那份文档|那份资料).{0,24}?(?:上次|之前|刚才).{0,14}?(?:提到|说过|提过)"
            + "|\\b(?:book|document|paper)\\s+(?:that\\s+)?I\\s+(?:mentioned|read|discussed)\\b");
    private static final Pattern TITLE = Pattern.compile("《([^《》\\r\\n]{1,300})》");
    private static final Pattern CHAPTER = Pattern.compile("(?i)第[零〇一二三四五六七八九十百千万两0-9]{1,10}[章节篇]|\\bchapter\\s+\\d{1,6}\\b");
    /** 偏好实体允许在独立检索词中移除，姓名等身份字段只允许整条拦截。 */
    private static final Pattern PREFERENCE_FIELD = Pattern.compile(
            "(?iu).*(?:偏好|喜好|口味|preference|taste).*");

    /** 拒绝将第一人称描述、身份、联系方式或凭证直接作为知识向量查询。 */
    private static final Pattern PRIVATE_TEXT = Pattern.compile(
            "(?iu)我|个人(?:信息|资料|画像)|姓名|年龄|身份证|住址|地址|手机|邮箱|电话|工号|账号|密码|密钥|任职|就职|公司|偏好"
            + "|@|https?://|\\d{7,}|\\b(?:I|my|mine|myself|email|phone|address|password|token|api[_-]?key|user[_-]?id)\\b");

    /**
     * 创建 DPL 节点，并注入负责生成资源调用计划的策略规划器。
     *
     * @param planner 负责判断本轮应使用知识库、长期记忆、技能或外部工具的语义路由规划器
     */
    public DplNode(SemanticRoutePlanner planner) { this.planner = planner; }

    /**
     * 根据语义规划结果校验已绑定资源，确定进入上下文检索还是直接回答分支，并清空上一轮遗留的证据和记忆。
     * 只有智能体已绑定且本轮计划明确选中的知识库或记忆库会进入后续检索节点。
     *
     * @param state 当前 LangGraph4j 图共享状态，包含智能体资源绑定、用户标识和策略规划结果
     * @return 写回图状态的 DPL 计划、CONTEXT 或 DIRECT 路由、资源状态，以及已清空的旧检索结果
     */
    public Map<String, Object> apply(AgentState state) {
        // 复制规划结果，避免后续修正规划字段时直接修改规划器返回的对象。
        boolean joint = "v2".equals(state.data().get("graphVersion"));
        Map<String, Object> plan = new LinkedHashMap<String, Object>(joint ? planner.authorize(state) : planner.plan(state));
        if (joint) {
            enforceDocumentScope(state, plan);
            // 偏好陈述仍需走正式提交和记忆抽取。这里仅减少无意义的资源读取，不把它当成寒暄。
            if (shortTermOnly(state, plan)) {
                plan.put("useKnowledge", false);
                plan.put("useMemory", false);
                plan.put("shortTermOnly", true);
            }
            if (Boolean.TRUE.equals(plan.get("useKnowledge")) && !Boolean.TRUE.equals(plan.get("tableRequested")))
                plan.put("query", knowledgeQuery(state, plan.get("query"), !Boolean.TRUE.equals(plan.get("useMemory"))));
        }
        // 只有“本轮计划使用”与“智能体已绑定对应资源”同时成立，才允许进入检索。
        boolean knowledge = Boolean.TRUE.equals(plan.get("useKnowledge")) && number(state.data().get("knowledgeId")) > 0;
        boolean hasMemory = number(state.data().get("memoryLibraryId")) > 0
                || Boolean.TRUE.equals(state.data().get("hasMemoryMounts"));
        boolean memory = Boolean.TRUE.equals(plan.get("useMemory")) && hasMemory;
        // 依赖资料尚未明确时即使资源已撤权，也需进入观察节点澄清，不能放行无依据的直答。
        String mode = knowledge || memory || joint && "MEMORY_FIRST".equals(plan.get("dependency")) ? "CONTEXT" : "DIRECT";
        plan.put("mode", mode);
        plan.put("useKnowledge", knowledge);
        plan.put("useMemory", memory);
        // 规划失败或不可用时明确记录原因；否则按实际选择的资源生成调试说明。
        plan.put("reason", ("FAILED".equals(plan.get("planningStatus")) || "UNAVAILABLE".equals(plan.get("planningStatus")))
                ? "资源规划不可用，未自动调用资源"
                : "USER_TITLE".equals(plan.get("documentSource")) ? "先按用户明示书名定位唯一可见版本"
                : "MEMORY_FIRST".equals(plan.get("dependency")) ? "先从长期记忆确认唯一资料，再限定版本检索"
                : knowledge && memory ? "计划查询知识库和长期记忆"
                : knowledge ? "计划查询知识库" : memory ? "计划读取长期记忆" : "本轮无需知识或记忆检索");
        plan.put("retrieval", knowledge ? "向量召回、重排序或文本召回" : "未执行知识检索");
        // 工具执行须经确认；这里记录授权状态，具体执行由后续节点处理。
        if (knowledge && Boolean.TRUE.equals(plan.get("tableRequested"))) {
            plan.put("reason", "明确的表格统计请求，验证已发布版本与字段范围");
            plan.put("retrieval", "结构化全量统计");
        }
        Object tools = plan.get("toolIds");
        boolean hasTools = tools instanceof List<?> && !((List<?>) tools).isEmpty();
        // 新图要求确认具体动作与最终参数，不能凭请求上的历史布尔值放行。
        boolean confirmed = !joint && confirmed(state, tools);
        if (Boolean.TRUE.equals(plan.get("shortTermOnly"))) plan.put("reason", "本轮偏好陈述或最近一轮原话已经足够，无需跨会话检索");
        if (Boolean.TRUE.equals(state.data().get("fastPath"))) plan.put("reason", "独立寒暄，无需访问资源");
        plan.put("toolsConfirmed", confirmed);
        plan.put("toolStatus", !hasTools ? "NOT_REQUIRED"
                : confirmed ? "AUTHORIZED" : "NEEDS_CONFIRMATION");
        // 创建本轮检索状态并清空旧证据，避免 DIRECT 分支沿用上一轮结果。
        Map<String, Object> retrieval = new LinkedHashMap<String, Object>();
        retrieval.put("knowledgeStatus", plan.getOrDefault("knowledgeStatus", "NOT_REQUIRED"));
        retrieval.put("memoryStatus", plan.getOrDefault("memoryStatus", "NOT_REQUIRED"));
        return Map.of("dpl", plan, "route", mode, "evidence", List.of(), "memories", List.of(),
                "retrievalNotice", "", "retrieval", retrieval, "observation", Map.of(),
                "observeRoute", "", "clarification", "", "retryBranch", "");
    }

    /**
     * 对无附加任务的陈述和明确的上一轮复述做确定性裁决，避免模型偶发扩大检索范围。
     * <p>只认用户原话。上一轮的助手总结、历史摘录或别人的记忆均不能作为短期命中。
     *
     * @param state DST 已将本轮问题追加到历史尾部的状态
     * @param plan 已经过权限检查的候选计划
     * @return 是否只需当前消息和会话内最近一次用户陈述
     */
    private boolean shortTermOnly(AgentState state, Map<String, Object> plan) {
        if ("MEMORY_FIRST".equals(plan.get("dependency")) || Boolean.TRUE.equals(plan.get("tableRequested"))
                || !state.<String>value("requestedSkillCode").orElse("").isBlank()
                || com.aic4j.model.ModelCallContext.hasAttachments()) return false;
        String message = state.<String>value("message").orElse("").strip();
        if (PREFERENCE.matcher(message).matches()) return true;
        if (!REPEAT_PREFERENCE.matcher(message).matches() || state.<Integer>value("historyTurns").orElse(6) <= 0
                || !(state.data().get("history") instanceof List<?> history) || history.size() < 2) return false;
        // 跳过当前用户消息。最近一条用户陈述不明确时保留原计划，避免把更早的内容当成上一轮。
        for (int i = history.size() - 2; i >= 0; i--) {
            if (!(history.get(i) instanceof Map<?, ?> item) || !"user".equals(item.get("role"))) continue;
            return item.get("content") instanceof String prior && PREFERENCE.matcher(prior.strip()).matches();
        }
        return false;
    }

    /**
     * 本地校验明确的文档指代。即使模型选了独立检索，或本轮没有有效计划，也不能跨越资料定位步骤。
     * <p>优先使用用户本轮或允许的近期历史中明确写出的书名。没有书名才查询当前主体的记忆。
     * 规划失败、目录缺失、权限撤销时不新增读取，保留依赖让观察节点要求澄清。
     *
     * @param state 已经 DST 裁剪并追加本轮消息的状态
     * @param plan 服务端核权后的计划副本，不能改写 NLU 的原始建议
     */
    private void enforceDocumentScope(AgentState state, Map<String, Object> plan) {
        String message = state.<String>value("message").orElse("");
        if (!"MEMORY_FIRST".equals(plan.get("dependency")) && !PRIOR_DOCUMENT.matcher(message).find()) return;
        plan.put("dependency", "MEMORY_FIRST");
        List<String> titles = userTitles(state);
        plan.put("documentSource", titles.isEmpty() ? "MEMORY" : "USER_TITLE");
        boolean valid = Set.of("MODEL_TOOL", "MODEL_JSON", "LOCAL_RULES").contains(String.valueOf(plan.get("planningStatus")));
        boolean knowledge = valid && "NOT_REQUIRED".equals(plan.get("knowledgeStatus"))
                && number(state.data().get("knowledgeId")) > 0;
        boolean memory = knowledge && titles.isEmpty() && "NOT_REQUIRED".equals(plan.get("memoryStatus"))
                && (number(state.data().get("memoryLibraryId")) > 0 || Boolean.TRUE.equals(state.data().get("hasMemoryMounts")));
        plan.put("useKnowledge", knowledge);
        plan.put("useMemory", memory);
        plan.put("memoryQuery", memory ? "我上次提到的书名或文档名" : "");
        plan.put("includeHistoricalMemory", false);
        // 章节由用户原话确定，模型猜出的书名不能进入向量服务或取代本地版本校验。
        Matcher chapter = CHAPTER.matcher(message);
        if (chapter.find()) plan.put("query", chapter.group());
    }

    /**
     * 只从用户原话读取带书名号的标题，排除助手生成内容、模型猜测及超出窗口的旧消息。
     * 同一标题只保留一份，多份不同标题交给下游澄清。
     *
     * @param state 经当前轮次短期历史限制的图状态
     * @return 仅包含书名号和标题，永不把整段用户历史交给知识服务
     */
    static List<String> userTitles(AgentState state) {
        Set<String> titles = new LinkedHashSet<>();
        Matcher current = TITLE.matcher(state.<String>value("message").orElse(""));
        while (current.find()) titles.add(current.group());
        if (titles.isEmpty() && state.<Integer>value("historyTurns").orElse(6) > 0
                && state.data().get("history") instanceof List<?> history) {
            for (Object entry : history) {
                if (!(entry instanceof Map<?, ?> item) || !"user".equals(item.get("role"))
                        || !(item.get("content") instanceof String content)) continue;
                Matcher quoted = TITLE.matcher(content);
                while (quoted.find()) titles.add(quoted.group());
            }
        }
        return List.copyOf(titles);
    }

    /**
     * 为首次召回、强制技能和只读补查提供一致的知识查询边界。
     * <p>优先使用不含明显身份信息的独立检索词，再尝试原话中出现的主题或章节。
     * 明确含个人描述、身份字段或混合记忆任务时禁止回退到完整原话。
     *
     * @param state 含原问和 NLU 明示实体的图状态
     * @param proposed 规划器提供的独立知识问题，补查时传空字符串
     * @param allowOriginal 仅单一知识任务允许使用通过检查的简短原问
     * @return 可提供给向量、重排服务的查询词；空串表示无法安全拆分，必须停止查询
     */
    static String knowledgeQuery(AgentState state, Object proposed, boolean allowOriginal) {
        String message = state.<String>value("message").orElse("").strip();
        String query = proposed instanceof String text ? text.strip() : "";
        Map<?, ?> entities = state.data().get("nlu") instanceof Map<?, ?> nlu
                && nlu.get("entities") instanceof Map<?, ?> fields ? fields : Map.of();
        if (!query.isBlank() && query.length() <= 2000 && !privateQuery(query, entities)
                && (allowOriginal || !query.equals(message))) return query;
        for (String key : List.of("topic", "主题", "章节", "chapter")) {
            if (entities.get(key) instanceof String topic && !topic.isBlank() && topic.length() <= 100
                    && message.contains(topic) && !privateQuery(topic, entities)) return topic.strip();
        }
        Matcher chapter = CHAPTER.matcher(message);
        if (chapter.find()) return chapter.group();
        // 保留原文回退限制。只对规划器给出的独立主题做减法，禁止从用户的完整自述中拼出查询。
        String topic = withoutPreferences(query, message, entities);
        if (!topic.isBlank()) return topic;
        return allowOriginal && message.length() <= 2000 && !privateQuery(message, entities) ? message : "";
    }

    /**
     * 从独立知识检索词中去掉本轮已识别的偏好值，保留可单独检索的公共主题。
     * <p>
     * 例如“轻松 教材目录”中“轻松”是个人偏好时，只查“教材目录”。若仍有第一人称、
     * 身份字段、联系方式或无意义的剩余字符，则保持拦截并交给观察节点澄清。
     *
     * @param query 规划器建议的检索词
     * @param message 用户本轮输入，不允许按此逻辑改写原话
     * @param entities 本轮明示的实体
     * @return 确认可以分离的主题，无法确认时返回空字符串
     */
    private static String withoutPreferences(String query, String message, Map<?, ?> entities) {
        if (query.isBlank() || query.length() > 2000 || query.equals(message) || PRIVATE_TEXT.matcher(query).find())
            return "";
        String result = query;
        for (Map.Entry<?, ?> entry : entities.entrySet()) {
            if (!(entry.getValue() instanceof String value) || value.isBlank()
                    || !PREFERENCE_FIELD.matcher(String.valueOf(entry.getKey())).matches()) continue;
            result = result.replace(value, " ");
        }
        if (query.equals(result)) return "";
        result = result.strip().replaceAll("\\s+", " ");
        // 清理后再次执行原有完整检查，不通过时不能改用包含个人信息的查询。
        if (privateQuery(result, entities) || !result.matches("(?s).*\\p{L}{2,}.*")) return "";
        return result;
    }

    /**
     * 同时检查敏感标记及被抽取出的个人字段。模型去掉“姓名”等字段名后也不能直接发送对应值。
     *
     * @param query 候选知识检索词
     * @param entities 本轮抽取的实体，不含历史记忆内容
     * @return 是否需要阻止该查询
     */
    private static boolean privateQuery(String query, Map<?, ?> entities) {
        if (PRIVATE_TEXT.matcher(query).find()) return true;
        for (Map.Entry<?, ?> entry : entities.entrySet()) {
            if (!(entry.getValue() instanceof String value) || value.isBlank()) continue;
            String key = String.valueOf(entry.getKey());
            if ((PRIVATE_TEXT.matcher(key).find() || PREFERENCE_FIELD.matcher(key).matches()
                    || key.matches("(?i)name|company|employer|age|user_?name|姓名|名字|单位"))
                    && query.contains(value)) return true;
        }
        return false;
    }

    /**
     * 检查本轮策略计划要求的技能工具是否已由调用方确认。
     * 如果请求显式提供了工具授权范围，还会检查计划中的每个工具是否都包含在确认范围内。
     *
     * @param state 当前图共享状态，包含用户确认状态和已确认工具标识
     * @param tools DPL 计划中的工具列表，可能为空或为其他节点返回的原始值
     * @return 所需工具均已确认时返回 true；未确认或确认范围不完整时返回 false
     */
    private boolean confirmed(AgentState state, Object tools) {
        // 未确认立即拒绝；若调用方没有提供单独的工具范围，则沿用整体确认结果。
        if (!Boolean.TRUE.equals(state.data().get("skillToolsConfirmed"))) return false;
        if (!Boolean.TRUE.equals(state.data().get("confirmToolScopeProvided"))) return true;
        // 提供了确认范围时，计划内每个工具都必须包含在已确认列表中。
        Object approved = state.data().get("confirmedToolIds");
        return tools instanceof List<?> && approved instanceof List<?> && ((List<?>) approved).containsAll((List<?>) tools);
    }
    /**
     * 将图状态中的动态值安全转换为长整型标识。
     * 非数字值（包括 null）按 0 处理，避免配置缺失时发生类型转换异常。
     *
     * @param value 待转换的状态字段值
     * @return 输入为 Number 时返回其长整型值，否则返回 0
     */
    private long number(Object value) { return value instanceof Number ? ((Number) value).longValue() : 0; }
}
