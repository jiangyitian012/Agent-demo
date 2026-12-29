package com.aic4j.graph;

import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.model.ModelCallContext;
import com.aic4j.graph.RetrievalDispatcher.Result;
import com.aic4j.graph.RetrievalDispatcher.Scope;
import com.aic4j.security.ConsoleContext;
import com.aic4j.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 上下文准备节点：根据 DPL 计划检索已绑定的知识库和当前实体的长期记忆。
 * 检索结果、执行状态及降级原因写回图状态，供 NLG 组织回答和调试界面展示。
 */
@Component
public class ContextNode implements NodeAction<AgentState> {
    private final KnowledgeManagementService knowledge;
    private final MemoryManagementService memory;
    private final ObjectMapper json;
    private final RagTableQueryPlanner tableQueries;
    private final com.aic4j.service.RagGrantService grants;
    private final RetrievalDispatcher dispatcher = new RetrievalDispatcher();
    @org.springframework.beans.factory.annotation.Value("${app.graph.retrieval-timeout-ms:30000}")
    private long timeoutMs = 30000L;
    private final PermissionService permissions;

    /** 应用停止时中断排队中的知识、记忆分支，释放专用工作线程。 */
    @jakarta.annotation.PreDestroy
    public void close() {
        dispatcher.close();
    }

    /**
     * 注入知识召回、记忆召回和构造检索请求所需的服务。
     *
     * @param knowledge 负责知识分片检索和重排序的知识库服务
     * @param memory 负责按智能体和实体范围读取长期记忆的服务
     * @param json 构造知识召回 JSON 请求的对象映射器
     */
    public ContextNode(
            KnowledgeManagementService knowledge,
            MemoryManagementService memory,
            ObjectMapper json) {
        this(knowledge, memory, json, null, null);
    }

    /**
     * 注入受控表格统计规划器；只有知识库在本轮被授权使用时才尝试统计。
     *
     * @param knowledge 知识库召回服务
     * @param memory 长期记忆读取服务
     * @param json JSON 对象映射器
     * @param tableQueries 精确统计规划器
     * @param grants 第三方自动导入版本授权服务
     */
    public ContextNode(KnowledgeManagementService knowledge, MemoryManagementService memory,
            ObjectMapper json, RagTableQueryPlanner tableQueries, com.aic4j.service.RagGrantService grants) {
        this(knowledge, memory, json, tableQueries, grants, null);
    }

    /**
     * 注入新图需要的只读服务。恢复断点后在调度工作线程之前再次核验操作者权限。
     *
     * @param knowledge 知识库召回及目标资料定位
     * @param memory 当前主体的长期记忆查询
     * @param json 检索参数的 JSON 编解码工具
     * @param tableQueries 结构化表格统计入口
     * @param grants 第三方凭据的资料版本授权
     * @param permissions 管理端成员实时权限服务
     */
    @org.springframework.beans.factory.annotation.Autowired
    public ContextNode(KnowledgeManagementService knowledge, MemoryManagementService memory,
            ObjectMapper json, RagTableQueryPlanner tableQueries, com.aic4j.service.RagGrantService grants,
            PermissionService permissions) {
        this.permissions = permissions;
        this.grants = grants;
        this.knowledge = knowledge;
        this.memory = memory;
        this.json = json;
        this.tableQueries = tableQueries;
    }

    /**
     * 按 DPL 计划准备知识证据和长期记忆，并记录两类资源的实际检索状态。
     * 知识检索先取 20 条候选，再保留最多 5 条；改写问题未命中时可按原文重试一次。
     * 记忆查询使用当前用户及实体条件；改写查询未命中时以原话最多补查一次，失败时记录 FAILED。
     *
     * @param state 包含 DPL 计划、资源绑定、用户身份、原始消息和调试开关的图状态
     * @return evidence、memories、retrievalNotice 与 retrieval；调试模式额外返回 contextDetail
     */
    public Map<String, Object> apply(AgentState state) {
        if (!"v2".equals(state.data().get("graphVersion"))) return read(state);
        Map<String, Object> plan = copyMap(state.data().get("dpl"));
        boolean retry = "RETRY".equals(state.data().get("observeRoute"));
        String retryBranch = state.<String>value("retryBranch").orElse("");
        boolean useKnowledge = Boolean.TRUE.equals(plan.get("useKnowledge"));
        boolean useMemory = Boolean.TRUE.equals(plan.get("useMemory"));
        boolean dependent = "MEMORY_FIRST".equals(plan.get("dependency"));
        if (retry) {
            // 补查由观察节点单独批准。只更新缺失的读分支，已经命中的另一分支保持原样。
            Map<String, Object> observation = copyMap(state.data().get("observation"));
            String replacement = String.valueOf(observation.getOrDefault("retryQuery", ""));
            if (dependent || number(observation.get("retryCount")) != 1 || replacement.isBlank()
                    || !retryBranch.equals(observation.get("retryBranch"))
                    || !("knowledge".equals(retryBranch) && useKnowledge || "memory".equals(retryBranch) && useMemory))
                throw new IllegalStateException("补查范围或次数无效");
            useKnowledge = useKnowledge && "knowledge".equals(retryBranch);
            useMemory = useMemory && "memory".equals(retryBranch);
            plan.put(useKnowledge ? "query" : "memoryQuery", boundedQuery(replacement));
        }
        // 无论来自规划、强制技能、旧检查点还是补查，提交给知识工作线程前都执行同一边界检查。
        if (useKnowledge)
            plan.put("query", DplNode.knowledgeQuery(state, plan.get("query"), !Boolean.TRUE.equals(plan.get("useMemory"))));
        // 断点恢复可能晚于最初规划，实际读取前补做成员权限复核。第三方版本范围仍在 read 中重新求取。
        if (ConsoleContext.optional() != null) {
            if (permissions == null) throw new SecurityException("无法核验当前账号的资源权限");
            Set<String> granted = permissions.effective(ConsoleContext.require());
            if (useKnowledge && (!granted.contains("tenant.knowledge.read")
                    || (RagTableQueryPlanner.explicitQuestion(state.<String>value("message").orElse(""))
                    && !granted.contains("tenant.knowledge.recall"))))
                throw new SecurityException("当前账号无权读取该知识资源");
            if (useMemory && !granted.contains("tenant.memory.read"))
                throw new SecurityException("当前账号无权读取长期记忆");
        }
        boolean debug = Boolean.TRUE.equals(state.data().get("debugMode"));
        Map<String, Object> retrieval = copyMap(state.data().get("retrieval"));
        Map<String, Object> details = retry ? copyMap(state.data().get("contextDetail")) : new LinkedHashMap<>();
        List<Object> traces = new ArrayList<Object>();
        if (retry && retrieval.get("branches") instanceof List<?> previous) traces.addAll(previous);
        String mode = dependent ? "MEMORY_FIRST" : useKnowledge && useMemory ? "PARALLEL"
                : useKnowledge ? "KNOWLEDGE_ONLY" : "MEMORY_ONLY";
        retrieval.put("executionMode", retry ? "RETRY" : mode);
        Scope scope = Scope.capture(number(state.data().get("knowledgeId")), Math.max(100, Math.min(120000, timeoutMs)));
        long start = System.currentTimeMillis();
        Future<Result> memoryJob = null;
        Future<Result> knowledgeJob = null;
        Result memoryResult = null;
        Result knowledgeResult = null;
        try {
            if (useMemory)
                memoryJob = dispatcher.submit(scope, "memory", branch(state, plan, "memory", List.of()));
            if (useKnowledge && !dependent)
                knowledgeJob = dispatcher.submit(scope, "knowledge", branch(state, plan, "knowledge", List.of()));
            if (useMemory) memoryResult = dispatcher.await(scope, memoryJob, "memory", start);
            if (useKnowledge && dependent) {
                // 优先使用短期窗口内用户明示的标题。历史里多个标题不能擅选一本，助手的猜测不参与定位。
                boolean userTitle = "USER_TITLE".equals(plan.get("documentSource"));
                List<?> references = userTitle ? DplNode.userTitles(state)
                        : memoryResult == null ? List.of() : memoryResult.items;
                if (references.isEmpty() || userTitle && references.size() > 1) {
                    knowledgeResult = new Result("knowledge", System.currentTimeMillis())
                            .failed("BLOCKED", "无法确定唯一的目标资料");
                    knowledgeResult.status.put("documentResolution", references.isEmpty() ? "MISSING" : "AMBIGUOUS");
                } else {
                    knowledgeJob = dispatcher.submit(scope, "knowledge", branch(state, plan, "knowledge", references));
                }
            }
            if (useKnowledge && knowledgeResult == null)
                knowledgeResult = dispatcher.await(scope, knowledgeJob, "knowledge", start);
        } finally {
            // 任一分支因撤权等原因提前退出时，取消仍在排队或运行的兄弟任务。
            if (memoryJob != null && !memoryJob.isDone()) memoryJob.cancel(true);
            if (knowledgeJob != null && !knowledgeJob.isDone()) knowledgeJob.cancel(true);
        }
        merge(memoryResult, retrieval, details, traces, retry);
        merge(knowledgeResult, retrieval, details, traces, retry);
        retrieval.put("branches", traces);
        Map<String, Object> updates = new LinkedHashMap<String, Object>();
        updates.put("retrieval", retrieval);
        updates.put("retrievalNotice", retrieval.getOrDefault("knowledgeReason", ""));
        updates.put("evidence", knowledgeResult == null ? state.data().getOrDefault("evidence", List.of()) : knowledgeResult.items);
        updates.put("memories", memoryResult == null ? state.data().getOrDefault("memories", List.of()) : memoryResult.items);
        if (debug) {
            details.put("branches", traces);
            details.put("executionMode", retrieval.get("executionMode"));
            updates.put("contextDetail", details);
        }
        return updates;
    }

    /**
     * 构造单个查询的快照。任务只保留运行该分支需要的字段，不捕获本轮完整 AgentState。
     * <p>记忆实体、计划键值和书名线索均在主线程复制后再提交，工作线程不写主图状态。
     *
     * @param state 已经核权的图输入
     * @param plan 原计划或受控补查计划
     * @param name knowledge 或 memory
     * @param references 需要先定位书名时回传的用户记忆
     * @return 查询任务，结果由主线程统一合并
     */
    private Callable<Result> branch(AgentState state, Map<String, Object> plan, String name, List<?> references) {
        boolean isMemory = "memory".equals(name);
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        for (String key : List.of("graphVersion", "agentId", "knowledgeId", "memoryLibraryId", "hasMemoryMounts",
                "skillAccessKeyId", "debugMode", "message"))
            if (state.data().get(key) != null) input.put(key, state.data().get(key));
        if (isMemory) {
            input.put("userKey", state.<String>value("userKey").orElse(""));
            input.put("memoryEntities", copyMap(state.data().get("memoryEntities")));
        }
        if (!references.isEmpty()) input.put("references", List.copyOf(references));
        input.put("dpl", Map.of("useMemory", isMemory, "useKnowledge", !isMemory,
                "query", isMemory ? "" : plan.getOrDefault("query", ""),
                "memoryQuery", isMemory ? plan.getOrDefault("memoryQuery", "") : "",
                "includeHistoricalMemory", Boolean.TRUE.equals(plan.get("includeHistoricalMemory"))));
        return new Callable<Result>() {
            /** 在工作线程的独立状态副本中执行读取，返回该资源专属字段。 */
            public Result call() {
                Result result = new Result(name, System.currentTimeMillis());
                Map<String, Object> response = read(new AgentState(input));
                result.items = (List<?>) response.get(isMemory ? "memories" : "evidence");
                for (Map.Entry<String, Object> field : copyMap(response.get("retrieval")).entrySet()) {
                    String key = field.getKey();
                    if (isMemory == key.startsWith("memory")) result.status.put(key, field.getValue());
                }
                result.detail = copyMap(response.get("contextDetail")).getOrDefault(name, Map.of());
                result.finishedAt = System.currentTimeMillis();
                return result;
            }
        };
    }

    /**
     * 从检查点恢复字符串键映射，忽略空值并创建独立容器，避免重试时改写先前的快照。
     * @param raw 不同序列化器恢复的状态值
     * @return 可局部修改的字段副本
     */
    private Map<String, Object> copyMap(Object raw) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>();
        if (raw instanceof Map<?, ?> map)
            for (Map.Entry<?, ?> field : map.entrySet())
                if (field.getKey() instanceof String name && field.getValue() != null) copy.put(name, field.getValue());
        return copy;
    }

    /**
     * 将一个已完成的结果合并到主线程，保留首次检索和补查的完整尝试记录。
     * @param result 当前分支结果，未调用时为空
     * @param retrieval 本轮资源状态
     * @param details 单步调试明细
     * @param traces 所有分支的实际时间段
     * @param retry 当前是否为一次补查
     */
    private void merge(Result result, Map<String, Object> retrieval, Map<String, Object> details,
            List<Object> traces, boolean retry) {
        if (result == null) return;
        String attempts = result.branch + "Attempts";
        if (retry && retrieval.get(attempts) instanceof List<?> old
                && result.status.get(attempts) instanceof List<?> extra) {
            List<Object> combined = new ArrayList<Object>(old);
            combined.addAll(extra);
            result.status.put(attempts, combined);
        }
        retrieval.putAll(result.status);
        details.put(result.branch, result.detail);
        traces.add(result.trace(retry ? 2 : 1));
    }

    /**
     * 复用知识召回、表格统计和实体记忆服务。旧图仍在节点内部按原文补查一次；
     * V2 仅执行本次获批的查询，是否重试留给观察节点，避免重复调用。
     *
     * @param state 原图完整状态或新图单分支的局部副本
     * @return 当前查询的命中证据、记忆及实际状态
     */
    private Map<String, Object> read(AgentState state) {
        boolean legacy = !"v2".equals(state.data().get("graphVersion"));
        long knowledgeId = number(state.data().get("knowledgeId"));
        String message = state.<String>value("message").orElse("");
        String userKey = state.<String>value("userKey").orElse("");
        Object rawPlan = state.data().get("dpl");
        Map<?, ?> plan = rawPlan instanceof Map<?, ?> ? (Map<?, ?>) rawPlan : Collections.emptyMap();
        // 新图中空查询意味着无法安全分离知识主题，不能再通过原始消息兜底。
        String query = legacy ? searchQuery(state, message) : plan.get("query") instanceof String text ? text : "";
        // 知识与长期记忆使用不同的查询词：优先采用规划器给出的个人信息查询。
        Object focused = plan.get("memoryQuery");
        String memoryQuery = focused instanceof String && !((String) focused).isBlank()
                ? boundedQuery((String) focused) : boundedQuery(message);
        // 缺失计划不得被当作允许，避免再次变成默认检索所有挂载资源。
        boolean useKnowledge = knowledgeId > 0 && Boolean.TRUE.equals(plan.get("useKnowledge"));
        boolean hasMemory = number(state.data().get("memoryLibraryId")) > 0 || Boolean.TRUE.equals(state.data().get("hasMemoryMounts"));
        boolean useMemory = hasMemory && Boolean.TRUE.equals(plan.get("useMemory"));
        boolean debug = Boolean.TRUE.equals(state.data().get("debugMode"));
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        List<?> evidence = Collections.emptyList();
        String notice = "";
        Map<String, Object> retrieval = new LinkedHashMap<String, Object>();
        retrieval.put("query", useKnowledge ? query : ""); retrieval.put("memoryQuery", useMemory ? memoryQuery : "");
        retrieval.put("knowledgeStatus", plan.containsKey("knowledgeStatus") ? plan.get("knowledgeStatus") : "NOT_REQUIRED");
        retrieval.put("memoryStatus", plan.containsKey("memoryStatus") ? plan.get("memoryStatus") : "NOT_REQUIRED");
        // 知识节点把问题送入知识库召回流程，只把证据写回状态，不在此处生成最终回答。
        // 表格统计与语义检索互斥。无需向向量或重排模型传递统计明细，也不能由前五条样本推算总数。
        boolean tableRequest = useKnowledge && tableQueries != null && RagTableQueryPlanner.explicitQuestion(message);
        long accessKey = number(state.data().get("skillAccessKeyId"));
        Set<Long> allowedVersions = null;
        // 只有实际绑定的第三方凭据可获得授权，兼容入口缺少凭据时不能回退为控制台身份。
        if (useKnowledge && accessKey != 0) {
            if (grants == null) throw new SecurityException("第三方知识权限无法核验");
            allowedVersions = tableRequest ? grants.statisticalVersions(accessKey, knowledgeId)
                    : grants.allowed(accessKey, knowledgeId, false);
            if (allowedVersions == null || allowedVersions.isEmpty())
                return blocked(debug, "UNAVAILABLE", "当前调用方没有可读取的资料版本");
        }
        if (useKnowledge && state.data().get("references") instanceof List<?> source) {
            List<String> references = new ArrayList<String>();
            for (Object item : source) if (item instanceof String content) references.add(content);
            List<List<String>> tags = ModelCallContext.knowledgeTagGroups(knowledgeId);
            Map<String, Object> target = knowledge.resolveMentionedDocument(knowledgeId, references,
                    allowedVersions, tags == null ? List.of() : tags);
            if (!"RESOLVED".equals(target.get("status")) || !(target.get("versionId") instanceof Number id))
                return blocked(debug, String.valueOf(target.get("status")), "请明确要查询的书名或文档名");
            if (allowedVersions != null && !allowedVersions.contains(id.longValue()))
                throw new SecurityException("目标版本不在授权范围内");
            allowedVersions = Set.of(id.longValue());
            retrieval.put("documentResolution", "RESOLVED");
        }
        if (useKnowledge && !tableRequest) {
            if (!legacy && query.isBlank()) {
                retrieval.put("knowledgeStatus", "BLOCKED");
                retrieval.put("knowledgeReason", "无法安全分离知识主题，未发送个人信息到知识检索服务");
                retrieval.put("queryRestricted", true);
                return Map.of("evidence", List.of(), "memories", List.of(), "retrieval", retrieval,
                        "retrievalNotice", retrieval.get("knowledgeReason"),
                        "contextDetail", debug ? Map.of("knowledge", retrieval) : Map.of());
            }
            ObjectNode input = json.createObjectNode();
            input.put("knowledgeId", knowledgeId);
            if (allowedVersions != null) input.set("permittedVersions", json.valueToTree(allowedVersions));
            input.put("queryText", query);
            // 先扩大候选范围，再由知识库服务按配置选择重排序或其他可用的检索方式。
            input.put("candidateK", 20);
            input.put("topK", 5);
            input.put("allowSqlFallback", true);
            // 若调用上下文配置了标签过滤，将这些条件交给知识库服务一并执行。
            List<List<String>> tagGroups = ModelCallContext.knowledgeTagGroups(knowledgeId);
            if (tagGroups != null && !tagGroups.isEmpty()) input.set("tagGroups", json.valueToTree(tagGroups));
            Map<String, Object> result =
                    debug ? knowledge.recallForDebug(input) : knowledge.recall(input);
            List<Map<String, Object>> attempts = new ArrayList<Map<String, Object>>();
            attempts.add(knowledgeAttempt(query, result));
            // 追问改写没有命中时，最多再以用户原话补查一次。
            String originalQuery = boundedQuery(message);
            if (legacy && "NO_HIT".equals(result.get("resultStatus")) && !originalQuery.equals(query)) {
                input.put("queryText", originalQuery);
                Map<String, Object> original =
                        debug ? knowledge.recallForDebug(input) : knowledge.recall(input);
                attempts.add(knowledgeAttempt(originalQuery, original));
                if ("HIT".equals(original.get("resultStatus"))) result = original;
            }
            // 记录召回命中、使用模式、重排序状态和所有尝试，便于定位未命中与降级原因。
            evidence = (List<?>) result.get("hits");
            notice = result.get("degradeReason") == null ? "" : String.valueOf(result.get("degradeReason"));
            retrieval.put("knowledgeStatus", result.get("resultStatus"));
            retrieval.put("knowledgeMode", result.get("recallMode"));
            retrieval.put("rerankStatus", result.getOrDefault("rerankStatus", "NOT_RUN"));
            retrieval.put("knowledgeReason", notice);
            retrieval.put("knowledgeAttempts", attempts);
            if (debug) details.put("knowledge", result.get("detail"));
        } else if (debug) details.put("knowledge", Map.of("status", retrieval.get("knowledgeStatus"), "reason", "本轮未执行知识检索"));
        // 精确统计只在本轮知识检索已获授权时执行；复杂或不明确的问题不得猜测全表结果。
        if (tableRequest) {
            Map<String, Object> tableResult = tableQueries.planForAccess(knowledgeId, message, accessKey, allowedVersions);
            String tableStatus = String.valueOf(tableResult.get("status"));
            if ("COMPLETE".equals(tableStatus) && tableResult.get("evidence") instanceof Map<?, ?>) {
                // 精确统计单独使用服务端已核验的证据，避免将 Top K 样本与全表数字混用。
                evidence = List.of(tableResult.get("evidence"));
                retrieval.put("knowledgeStatus", "HIT");
                retrieval.put("knowledgeMode", "STRUCTURED");
                retrieval.put("tableStatus", "COMPLETE");
            } else {
                retrieval.put("tableStatus", "UNAVAILABLE");
                Object reason = tableResult.getOrDefault("reason", "授权快照中没有唯一且可靠的匹配字段");
                retrieval.put("tableReason", reason);
                evidence = List.of();
                notice = reason + "。本轮不可使用召回样本推算全表。";
                retrieval.put("knowledgeStatus", "NO_HIT");
                retrieval.put("knowledgeReason", notice);
            }
            if (debug) details.put("knowledge", Map.of("status", retrieval.get("tableStatus"),
                    "mode", "STRUCTURED", "reason", notice));
        }
        // 记忆读取同时使用 userKey 与实体条件，避免不同用户的长期记忆互相串用。
        Map<String, String> entities = new LinkedHashMap<String, String>();
        Object rawEntities = state.data().get("memoryEntities");
        if (rawEntities instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) rawEntities).entrySet()) {
                if (entry.getKey() instanceof String && entry.getValue() instanceof String)
                    entities.put((String) entry.getKey(), (String) entry.getValue());
            }
        }
        // 未选中记忆或读取失败时保留空列表，避免误把上一轮的记忆传给 NLG。
        List<String> recalled = Collections.emptyList();
        if (useMemory) {
        try {
            Map<String, Object> memoryResult =
                    memory.recallForDebug(
                            number(state.data().get("agentId")), userKey, entities, memoryQuery,
                            Boolean.TRUE.equals(plan.get("includeHistoricalMemory")));
            recalled = (List<String>) memoryResult.get("memories");
            List<Map<String, Object>> memoryAttempts = new ArrayList<Map<String, Object>>();
            memoryAttempts.add(memoryAttempt(memoryQuery, recalled));
            // 改写可能改变原文语言或丢失检索对象；未命中时只在相同授权范围内补查用户原话。
            String originalMemoryQuery = boundedQuery(message);
            if (legacy && recalled.isEmpty() && !originalMemoryQuery.equals(memoryQuery)) {
                Map<String, Object> original = memory.recallForDebug(
                        number(state.data().get("agentId")), userKey, entities, originalMemoryQuery,
                        Boolean.TRUE.equals(plan.get("includeHistoricalMemory")));
                List<String> originalMemories = (List<String>) original.get("memories");
                memoryAttempts.add(memoryAttempt(originalMemoryQuery, originalMemories));
                if (!originalMemories.isEmpty()) {
                    memoryResult = original;
                    recalled = originalMemories;
                }
            }
            retrieval.put("memoryAttempts", memoryAttempts);
            // 普通对话只返回检索模式与降级原因；完整明细仅在调试模式展示。
            memoryStatus(memoryResult, retrieval);
            if (debug) details.put("memory", memoryResult);
            retrieval.put("memoryStatus", !legacy && recalled.isEmpty() ? "NO_HIT" : "READ");
            // 实体标识缺失时更换检索词也无法命中。只在所有挂载均缺少主体时才停止本分支。
            if (!legacy && recalled.isEmpty() && missingAllEntities(memoryResult)) {
                retrieval.put("memoryStatus", "MISSING_ENTITY_ID");
                retrieval.put("memoryReason", "缺少已绑定的记忆实体标识，未执行个人记忆查询");
            }
        } catch (SecurityException denied) {
            throw denied;
        } catch (com.aic4j.service.MemoryAccessDeniedException denied) {
            throw new SecurityException("当前主体无权访问记忆库", denied);
        } catch (RuntimeException error) {
            // 长期记忆读取异常不暴露内部异常细节，状态中保留失败原因供调用方判断。
            retrieval.put("memoryStatus", "FAILED");
            retrieval.put("memoryReason", "长期记忆读取失败，请检查服务状态");
            if (debug) details.put("memory", Map.of("status", "FAILED", "reason", "长期记忆读取失败", "libraries", List.of(), "memories", List.of()));
        }
        } else if (debug) details.put("memory", Map.of("libraries", List.of(), "memories", List.of(), "status", retrieval.get("memoryStatus")));
        Map<String, Object> updates = new LinkedHashMap<String, Object>();
        updates.put("evidence", evidence);
        updates.put("memories", recalled);
        updates.put("retrievalNotice", notice);
        updates.put("retrieval", retrieval);
        if (debug) updates.put("contextDetail", details);
        return updates;
    }

    /**
     * 检查所有挂载是否都缺少所需实体标识。有任一可读取的库时保留正常的召回状态。
     *
     * @param result 记忆服务返回的当前主体查询详情
     * @return 有挂载且每个挂载都因缺少实体被跳过时返回 true
     */
    private boolean missingAllEntities(Map<String, Object> result) {
        if (!(result.get("libraries") instanceof List<?> libraries) || libraries.isEmpty()) return false;
        for (Object item : libraries)
            if (!(item instanceof Map<?, ?> library) || !"MISSING_ENTITY_ID".equals(library.get("status"))) return false;
        return true;
    }

    /**
     * 资料范围无法确定时直接结束知识分支，不允许使用全库文本回退。
     * @param debug 是否返回本次诊断
     * @param resolution MISSING、AMBIGUOUS 或 UNAVAILABLE
     * @param reason 不泄露未授权标题的说明
     * @return 空证据和阻断原因
     */
    private Map<String, Object> blocked(boolean debug, String resolution, String reason) {
        String status = "UNAVAILABLE".equals(resolution) ? "UNAVAILABLE" : "BLOCKED";
        Map<String, Object> retrieval = Map.of("documentResolution", resolution, "knowledgeStatus", status,
                "knowledgeReason", reason);
        return Map.of("evidence", List.of(), "memories", List.of(), "retrieval", retrieval,
                "retrievalNotice", reason, "contextDetail", debug ? Map.of("knowledge", retrieval) : Map.of());
    }

    /**
     * 按 DPL 计划、NLU 改写结果、用户原文的顺序选择知识检索词。
     * 无论命中哪个来源，都通过 boundedQuery 限制长度。
     *
     * @param state 可能包含 dpl.query 和 nlu.searchQuery 的图状态
     * @param message 本轮用户原始消息，作为前两者为空时的兜底
     * @return 长度受限的知识检索词
     */
    private String searchQuery(AgentState state, String message) {
        Object plan = state.data().get("dpl");
        if (plan instanceof Map<?, ?>) {
            Object value = ((Map<?, ?>) plan).get("query");
            if (value instanceof String && !((String) value).isBlank()) return boundedQuery((String) value);
        }
        Object nlu = state.data().get("nlu");
        if (nlu instanceof Map<?, ?>) {
            Object value = ((Map<?, ?>) nlu).get("searchQuery");
            if (value instanceof String && !((String) value).isBlank()) return boundedQuery((String) value);
        }
        return boundedQuery(message);
    }

    /**
     * 将检索词限制在 2000 个 UTF-16 字符内；超长时保留开头和结尾并避免截断代理对。
     *
     * @param value 待发送给检索服务的查询文本
     * @return 原文或以换行连接首尾的限长文本
     */
    private String boundedQuery(String value) {
        if (value.length() <= 2000) return value;
        int end = Character.isHighSurrogate(value.charAt(999)) ? 999 : 1000;
        int start = value.length() - (1999 - end);
        if (Character.isLowSurrogate(value.charAt(start))) start++;
        return value.substring(0, end) + "\n" + value.substring(start);
    }

    /**
     * 汇总各记忆库的排序模式，以及包含“不可用”或“尚未就绪”的原因。
     * 模式和原因分别去重后写入 retrieval，不覆盖调用方设置的整体读写状态。
     *
     * @param result 记忆服务返回的 libraries 及其 ranking 明细
     * @param retrieval 将被补充 memoryMode、memoryReason 的本轮检索状态
     */
    private void memoryStatus(Map<String, Object> result, Map<String, Object> retrieval) {
        Object libraries = result.get("libraries");
        if (!(libraries instanceof List<?>)) return;
        Set<String> modes = new LinkedHashSet<String>();
        Set<String> reasons = new LinkedHashSet<String>();
        for (Object library : (List<?>) libraries) {
            if (!(library instanceof Map<?, ?>)) continue;
            Object ranking = ((Map<?, ?>) library).get("ranking");
            if (!(ranking instanceof Map<?, ?>)) continue;
            Object mode = ((Map<?, ?>) ranking).get("mode");
            Object reason = ((Map<?, ?>) ranking).get("reason");
            if (mode instanceof String) modes.add((String) mode);
            if (reason instanceof String && (((String) reason).contains("不可用")
                    || ((String) reason).contains("尚未就绪"))) reasons.add((String) reason);
        }
        if (!modes.isEmpty()) retrieval.put("memoryMode", String.join("、", modes));
        if (!reasons.isEmpty()) retrieval.put("memoryReason", String.join("；", reasons));
    }

    /**
     * 整理一次知识召回的查询词、结果状态和召回模式。
     *
     * @param query 本次尝试使用的检索词
     * @param result 知识库服务返回的数据，缺少状态或模式时记为 FAILED
     * @return 供图调试使用的单次召回记录
     */
    private Map<String, Object> knowledgeAttempt(String query, Map<String, Object> result) {
        Map<String, Object> attempt = new LinkedHashMap<String, Object>();
        attempt.put("query", query);
        attempt.put("status", result.getOrDefault("resultStatus", "FAILED"));
        attempt.put("mode", result.getOrDefault("recallMode", "FAILED"));
        return attempt;
    }

    /**
     * 记录记忆查询使用的检索词和结果数量，便于区分改写与原话补查。
     *
     * @param query 本次检索词
     * @param recalled 本次符合当前实体和授权范围的记忆
     * @return 单次尝试的查询词和命中数量
     */
    private Map<String, Object> memoryAttempt(String query, List<String> recalled) {
        return Map.of("query", query, "matchedCount", recalled.size());
    }

    /**
     * 安全读取图状态中的数字标识。
     *
     * @param value 状态字段的原始值
     * @return 数字对应的 long 值；不是 Number 时返回 0
     */
    private long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }
}
