package com.aic4j.service.impl.memory;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemoryEventMeta;
import com.aic4j.entity.MemoryMount;
import com.aic4j.entity.MemoryRule;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryDetailMapper;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemoryEventMetaMapper;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.mapper.MemoryRuleMapper;
import com.aic4j.service.MemorySemanticService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 读取本轮允许使用的长期记忆，普通对话与调试使用相同的筛选路径。
 * <p>
 * 先按租户、库和实体取得条目，再用这些主键分批查询详情。一次挂载结束后释放查询结果，
 * 禁止把用户数据缓存在服务实例中。记忆抽取、更新和事务仍由管理服务负责。
 */
final class MemoryRecall {
    private static final int BATCH_SIZE = 500;
    private final AgentMapper agents;
    private final MemoryMountMapper mounts;
    private final MemoryEntryMapper entries;
    private final MemoryDetailMapper details;
    private final MemoryEventMetaMapper eventMetadata;
    private final MemoryRuleMapper rules;
    private final MemorySemanticService semantic;
    private final ObjectMapper json;

    /**
     * @param agents 当前租户的智能体
     * @param mounts 库挂载和实体规则
     * @param entries 严格按实体过滤的记忆正文
     * @param details 类型、状态与有效期
     * @param eventMetadata 结构化事件区间
     * @param rules 画像字段定义
     * @param semantic 过滤后的语义排序服务
     * @param json 解析已保存的挂载与规则配置
     */
    MemoryRecall(AgentMapper agents, MemoryMountMapper mounts, MemoryEntryMapper entries,
            MemoryDetailMapper details, MemoryEventMetaMapper eventMetadata, MemoryRuleMapper rules,
            MemorySemanticService semantic, ObjectMapper json) {
        this.agents = agents;
        this.mounts = mounts;
        this.entries = entries;
        this.details = details;
        this.eventMetadata = eventMetadata;
        this.rules = rules;
        this.semantic = semantic;
        this.json = json;
    }

    /**
     * 调试返回最终文本和各库过滤原因，不重复查询已排序的条目。
     *
     * @param agentId 智能体标识
     * @param userKey 内部主体
     * @param entities 通过身份校验的实体字段
     * @param query 当前问题
     * @param history 是否读取旧画像，空值时根据问题判断
     * @return 含召回文本、耗时和各库统计的调试信息
     */
    Map<String, Object> debug(long agentId, String userKey, Map<String, String> entities, String query, Boolean history) {
        Map<String, Object> trace = new LinkedHashMap<>();
        long start = System.nanoTime();
        trace.put("memories", read(agentId, userKey, entities, query, trace, history));
        trace.put("latencyMs", (System.nanoTime() - start) / 1_000_000L);
        return trace;
    }

    /**
     * 遍历智能体的记忆挂载，按实体、规则、状态、过期时间和事件时间筛选后进行相关性排序。
     * 具体问题最多返回 5 条；宽泛问题会按记忆类型均衡选择，最多返回 20 条。
     *
     * @param agentId 发起召回的智能体标识
     * @param userKey 默认的第三方用户标识
     * @param memoryEntities 不同挂载使用的实体字段映射
     * @param query 记忆检索问题
     * @param trace 非空时接收每个记忆库的筛选与排序过程
     * @param includeHistorical 非空时显式控制历史画像；为 null 时根据问题判断
     * @return 去重后适合加入模型上下文的记忆文本
     */
    List<String> read(
            long agentId,
            String userKey,
            Map<String, String> memoryEntities,
            String query,
            Map<String, Object> trace,
            Boolean includeHistorical) {
        List<Map<String, Object>> libraryTrace = new ArrayList<Map<String, Object>>();
        if (trace != null) {
            trace.put("libraries", libraryTrace);
            trace.put("agentId", agentId);
            trace.put("query", query);
        }
        Agent agent = agents.selectById(agentId);
        if (agent == null) {
            if (trace != null) {
                trace.put("reason", "智能体已不存在");
            }
            return List.of();
        }
        boolean includeHistory = includeHistorical == null ? asksForMemoryHistory(query) : includeHistorical;
        if (trace != null) {
            trace.put("includeHistory", includeHistory);
        }

        // 1. 挂载列表按库号读取，旧智能体仅在没有显式挂载时启用默认库。
        List<MemoryMount> bindings = mounts.selectList(new QueryWrapper<MemoryMount>()
                .eq("agent_id", agentId).orderByAsc("library_id"));
        if (bindings.isEmpty() && agent.memoryLibraryId != null) {
            MemoryMount implicit = new MemoryMount();
            implicit.libraryId = agent.memoryLibraryId;
            implicit.ruleIdsJson = "[]";
            bindings = List.of(implicit);
        }

        // 2. 每个库独立筛选、排序。不同实体永远不共享批量读取结果。
        RecallResult result = new RecallResult();
        for (MemoryMount binding : bindings) {
            String entityId = MemoryEntityId.resolve(String.valueOf(binding.libraryId),
                    binding.entityIdField, userKey, memoryEntities);
            Map<String, Object> detailTrace = null;
            if (trace != null) {
                detailTrace = new LinkedHashMap<>();
                detailTrace.put("libraryId", binding.libraryId);
                String field = binding.entityIdField;
                detailTrace.put("entityIdField", field == null || field.isEmpty() ? "external_user_id" : field);
                detailTrace.put("entityId", entityId);
                detailTrace.put("accessMode", binding.accessMode);
                libraryTrace.add(detailTrace);
            }
            if (entityId == null) {
                if (trace != null) {
                    detailTrace.put("status", "MISSING_ENTITY_ID");
                }
                continue;
            }
            readLibrary(binding, entityId, query, includeHistory, result, detailTrace);
        }
        return result.select(MemoryRelevance.broad(query));
    }

    /**
     * 限制实体后才允许查询详情，未关联事件排在普通候选之后参与排序。
     *
     * @param binding 当前挂载
     * @param entityId 已确认的库内主体，保留大小写和空格
     * @param query 本轮检索问题
     * @param includeHistory 是否允许已替代的画像
     * @param result 本轮跨库结果，保持挂载遍历顺序
     * @param trace 当前库的调试信息，普通问答传空值
     */
    private void readLibrary(MemoryMount binding, String entityId, String query, boolean includeHistory,
            RecallResult result, Map<String, Object> trace) {
        List<Long> ruleIds = new ArrayList<>();
        for (JsonNode id : parse(binding.ruleIdsJson)) {
            ruleIds.add(id.asLong());
        }
        List<MemoryEntry> found = entries.selectList(new QueryWrapper<MemoryEntry>()
                .eq("library_id", binding.libraryId)
                .apply("CAST(user_key AS BINARY) = CAST({0} AS BINARY)", entityId)
                .orderByDesc("id").last("LIMIT 5000"));
        Candidates batch = loadDetails(found);
        batch.filter(found, ruleIds, includeHistory, query);
        Map<String, Object> ranking = trace == null ? null : new LinkedHashMap<>();
        List<MemoryEntry> ranked = semantic.rankForDebug(binding.libraryId, query, batch.eligible, ranking, batch.fieldNames);

        List<Map<String, Object>> selected = new ArrayList<>();
        for (MemoryEntry item : ranked) {
            MemoryDetail detail = batch.byEntry.get(item.id);
            String kind = detail == null ? "FACT" : detail.type;
            if (detail != null && "DEFERRED".equals(detail.status)) {
                kind = "DEFERRED";
            }
            String content = describe(item, detail, batch.events.get(item.id), kind);
            if (!result.add(kind, content)) {
                continue;
            }
            if (trace != null && selected.size() < 20) {
                Map<String, Object> view = new LinkedHashMap<>();
                view.put("entryId", item.id);
                view.put("content", content);
                selected.add(view);
            }
        }
        if (trace != null) {
            trace.put("ruleIds", ruleIds);
            trace.put("status", "READ");
            trace.put("found", found.size());
            trace.put("inactiveOrExpired", batch.inactive);
            trace.put("filteredByRule", batch.byRule);
            trace.put("filteredByContext", batch.byContext);
            trace.put("eligible", batch.eligible.size());
            trace.put("unresolved", batch.unresolved.size());
            trace.put("ranking", ranking);
            trace.put("rankedCount", ranked.size());
            trace.put("selected", selected);
        }
    }

    /**
     * 控制 IN 参数个数，非事件不查事件表，空批次不发送 SQL。
     *
     * @param found 当前库、当前主体已经筛出的条目
     * @return 仅当前挂载可用的详情快照
     */
    private Candidates loadDetails(List<MemoryEntry> found) {
        Candidates batch = new Candidates();
        for (int start = 0; start < found.size(); start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, found.size());
            List<Long> ids = new ArrayList<>();
            for (MemoryEntry item : found.subList(start, end)) {
                ids.add(item.id);
            }
            List<Long> eventIds = new ArrayList<>();
            for (MemoryDetail detail : details.selectByIds(ids)) {
                batch.byEntry.put(detail.id, detail);
                if ("EVENT".equals(detail.type)) {
                    eventIds.add(detail.id);
                }
            }
            if (!eventIds.isEmpty()) {
                for (MemoryEventMeta event : eventMetadata.selectByIds(eventIds)) {
                    batch.events.put(event.id, event);
                }
            }
        }
        return batch;
    }

    /** 单库的筛选计数与中间结果。不存在详情的旧条目只在挂载不限规则时按事实使用。 */
    private final class Candidates {
        private final Map<Long, MemoryDetail> byEntry = new HashMap<>();
        private final Map<Long, MemoryEventMeta> events = new HashMap<>();
        private final Map<Long, Set<String>> profileCodes = new HashMap<>();
        private final Map<Long, String> fieldNames = new HashMap<>();
        private final List<MemoryEntry> eligible = new ArrayList<>();
        private final List<MemoryEntry> unresolved = new ArrayList<>();
        private int inactive;
        private int byRule;
        private int byContext;

        /**
         * 先判断状态和有效期，再应用挂载规则与事件时间窗口。只有合格条目可以交给语义模型。
         *
         * @param found 按新到旧排列的记忆
         * @param ruleIds 空列表表示未限定规则
         * @param history 是否允许历史画像
         * @param query 用于判断事件意图和时间范围的问题
         */
        void filter(List<MemoryEntry> found, List<Long> ruleIds, boolean history, String query) {
            LocalDateTime now = LocalDateTime.now();
            for (MemoryEntry item : found) {
                MemoryDetail detail = byEntry.get(item.id);
                if (detail == null) {
                    if (ruleIds.isEmpty()) {
                        eligible.add(item);
                    } else {
                        byRule++;
                    }
                    continue;
                }
                boolean historical = history && "PROFILE".equals(detail.type) && "SUPERSEDED".equals(detail.status);
                boolean deferred = "DEFERRED".equals(detail.status) && "EVENT".equals(detail.type);
                boolean expired = detail.expiresAt != null && !detail.expiresAt.isAfter(now);
                if (expired || !("ACTIVE".equals(detail.status) || historical || deferred)) {
                    inactive++;
                    continue;
                }
                if (!ruleIds.isEmpty() && !ruleIds.contains(detail.ruleId)) {
                    byRule++;
                    continue;
                }
                if ("PROFILE".equals(detail.type)) {
                    if (!profileFieldExists(detail)) {
                        byContext++;
                        continue;
                    }
                    fieldNames.put(item.id, Objects.toString(detail.fieldName, "") + " " + Objects.toString(detail.fieldCode, ""));
                }
                if (!MemoryEventRecall.include(detail, events.get(item.id), item.content, query, now)) {
                    byContext++;
                    continue;
                }
                if (deferred) {
                    unresolved.add(item);
                } else {
                    eligible.add(item);
                }
            }
            eligible.addAll(unresolved);
        }

        /**
         * 同一挂载的同一画像规则只读取一次。已移除字段不得重新进入上下文。
         *
         * @param detail 画像条目详情
         * @return 当前规则仍声明该字段时返回 true
         */
        private boolean profileFieldExists(MemoryDetail detail) {
            if (detail.ruleId == null) {
                return false;
            }
            Set<String> codes = profileCodes.get(detail.ruleId);
            if (codes == null) {
                codes = new LinkedHashSet<>();
                MemoryRule rule = rules.selectById(detail.ruleId);
                if (rule != null) {
                    for (JsonNode field : parse(rule.fieldsJson)) {
                        codes.add(field.path("code").asText());
                    }
                }
                profileCodes.put(detail.ruleId, codes);
            }
            return codes.contains(detail.fieldCode);
        }
    }

    /**
     * 为模型显式标注历史画像、待确认事件和技能来源，避免把旧偏好当作当前结论。
     *
     * @param item 记忆正文
     * @param detail 详情，历史兼容数据允许为空
     * @param event 结构化事件时间，非事件为空
     * @param kind 召回分类
     * @return 提供给模型和调试面的同一段文字
     */
    private String describe(MemoryEntry item, MemoryDetail detail, MemoryEventMeta event, String kind) {
        if (detail == null) {
            return item.content;
        }
        String content = MemoryEventRecall.label(detail, event, item.content);
        if ("PROFILE".equals(kind)) {
            String label = "SUPERSEDED".equals(detail.status) ? "历史画像（已替代，不代表当前偏好）" : "当前画像";
            String captured = detail.capturedAt == null ? "" : "，记录时间=" + detail.capturedAt;
            return label + captured + "，" + Objects.toString(detail.fieldName, "") + "：" + content;
        }
        if ("SKILL".equals(kind)) {
            return "可参考的历史方法：" + content;
        }
        return content;
    }

    /** 只有用户明确询问过去时，才将已替代画像作为历史证据。
     * @param query 检索问题。
     * @return 能匹配历史时间表达时返回 true
     */
    private boolean asksForMemoryHistory(String query) {
        if (query == null) {
            return false;
        }
        String text = query.toLowerCase(Locale.ROOT);
        for (String term : new String[] {"以前", "之前", "过去", "曾经", "原来", "原先", "最初", "旧值", "历史", "previous", "formerly", "used to"}) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析保存的记忆配置 JSON；值为 null 时按空数组处理。
     *
     * @param value 已保存的 JSON 文本
     * @return 解析后的 JSON 节点
     */
    private JsonNode parse(String value) {
        try {
            return json.readTree(value == null ? "[]" : value);
        } catch (Exception error) {
            throw new IllegalStateException("记忆配置数据格式错误", error);
        }
    }

}
