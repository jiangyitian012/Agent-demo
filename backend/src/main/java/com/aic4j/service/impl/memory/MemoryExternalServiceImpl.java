package com.aic4j.service.impl.memory;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.service.MemoryAccessDeniedException;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.MemoryExternalService;
import com.aic4j.service.MemoryManagementService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

/**
 * 第三方长期记忆服务：在已认证智能体的挂载和规则范围内处理实体记忆。
 * 写入支持直接保存和异步抽取，并通过请求记录实现幂等；查询和变更都要验证实体归属。
 */
@Service
public class MemoryExternalServiceImpl implements MemoryExternalService {
    private final AgentMapper agents;
    private final MemoryMountMapper mounts;
    private final MemoryRuleMapper rules;
    private final MemoryEntryMapper entries;
    private final MemoryDetailMapper details;
    private final MemoryEventMetaMapper eventMetadata;
    private final MemoryTaskMapper tasks;
    private final MemoryExternalRequestMapper requests;
    private final MemoryManagementService memory;
    private final ObjectMapper json;

    /**
     * 注入第三方记忆授权、幂等请求和实体记忆处理所需的数据访问接口。
     *
     * @param agents 智能体数据访问接口
     * @param mounts 智能体记忆库挂载数据访问接口
     * @param rules 记忆抽取规则数据访问接口
     * @param entries 长期记忆条目数据访问接口
     * @param details 记忆类型、状态及归属详情数据访问接口
     * @param eventMetadata 事件结构化时间数据访问接口
     * @param tasks 异步记忆抽取任务数据访问接口
     * @param requests 第三方幂等请求记录数据访问接口
     * @param memory 执行实际记忆写入和任务管理的服务
     * @param json 构造候选数据并处理 JSON 的工具
     */
    public MemoryExternalServiceImpl(
            AgentMapper agents,
            MemoryMountMapper mounts,
            MemoryRuleMapper rules,
            MemoryEntryMapper entries,
            MemoryDetailMapper details,
            MemoryEventMetaMapper eventMetadata,
            MemoryTaskMapper tasks,
            MemoryExternalRequestMapper requests,
            MemoryManagementService memory,
            ObjectMapper json) {
        this.agents = agents;
        this.mounts = mounts;
        this.rules = rules;
        this.entries = entries;
        this.details = details;
        this.eventMetadata = eventMetadata;
        this.tasks = tasks;
        this.requests = requests;
        this.memory = memory;
        this.json = json;
    }

    /**
     * 为第三方实体直接写入一条记忆，或按指定规则创建异步抽取任务。
     * 写入前校验智能体对目标库及规则的权限，并用幂等键与请求内容定位或创建请求记录；
     * 已有相同请求时返回已有事件状态，不重复创建任务或记忆。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 智能体已挂载的目标记忆库标识
     * @param key 调用方提供的 Idempotency-Key，要求 1～128 个非空 ASCII 字符
     * @param input 包含实体标识和记忆内容，异步模式还包含待抽取文本及规则列表
     * @param async true 创建异步抽取任务；false 直接提交结构化记忆候选
     * @return 与当前实体及规则范围相符的请求事件视图
     * @throws IllegalArgumentException 幂等键、规则列表或输入字段不符合要求时抛出
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> add(
            long agentId, long libraryId, String key, JsonNode input, boolean async) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, true);
        if (key == null || !key.matches("[\\x21-\\x7E]{1,128}"))
            throw new IllegalArgumentException("Idempotency-Key 必须是 1 至 128 个非空 ASCII 字符");
        List<Long> selected = new ArrayList<Long>();
        // 异步请求允许选择 1～10 条授权规则；直接写入则只校验一个规则及结构化候选。
        if (async) {
            JsonNode ids = input.path("ruleIds");
            if (!ids.isArray() || ids.isEmpty() || ids.size() > 10)
                throw new IllegalArgumentException("请选择 1 至 10 条规则");
            for (JsonNode node : ids) {
                long id = identifier(node, "规则 ID");
                if (!allowed.contains(id)) throw denied();
                if (selected.contains(id)) throw new IllegalArgumentException("规则不能重复");
                selected.add(id);
            }
            required(input, "text", 32000);
        } else {
            long id = identifier(input.path("ruleId"), "规则 ID");
            if (!allowed.contains(id)) throw denied();
            MemoryRule rule = rules.selectById(id);
            validateCandidate(rule, input);
            selected.add(id);
        }
        String subject = hash(libraryId + "\n" + entity);
        String payload = hash((async ? "ASYNC\n" : "DIRECT\n") + canonical(input));
        // 将实体、幂等键和请求内容映射为固定长度摘要，再由 begin 检查重复与内容冲突。
        Begin begin = begin(agentId, libraryId, subject, hash(key), payload);
        MemoryExternalRequest record = begin.request();
        // 只有首次创建的幂等请求才执行写入或排队；重复请求直接返回之前的结果。
        if (begin.created()) {
            if (async) {
                memory.enqueueExternal(
                        agentId,
                        libraryId,
                        entity,
                        selected,
                        record.id,
                        required(input, "text", 32000));
                record.status = "ACCEPTED";
                requests.updateById(record);
            } else {
                ObjectNode candidate = json.createObjectNode();
                for (String name :
                        new String[] {
                            "type", "fieldCode", "content", "eventTime", "eventState", "skillName"
                        }) if (input.hasNonNull(name)) candidate.set(name, input.get(name));
                int count =
                        memory.addExternal(
                                agentId, libraryId, entity, selected.get(0), record.id, candidate);
                record.status = count == 0 ? "COMPLETED_EMPTY" : "COMPLETED";
                record.resultCount = count;
                requests.updateById(record);
            }
        }
        return eventView(record, entity, allowed);
    }

    /**
     * 查询第三方记忆写入事件，或重试其中失败的抽取任务。
     * 事件必须属于当前智能体、记忆库和请求实体；重试时还需具备写入授权。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 事件所属记忆库标识
     * @param eventId 写入请求生成的事件标识
     * @param input 包含当前实体标识的请求数据
     * @param retry true 时重试该事件中状态为 FAILED 的任务
     * @return 当前授权范围内的事件及任务状态
     * @throws MemoryConflictException 请求重试但没有可重试的失败任务时抛出
     */
    @Transactional
    public Map<String, Object> event(
            long agentId, long libraryId, String eventId, JsonNode input, boolean retry) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, retry);
        if (eventId == null || !eventId.matches("[0-9a-f-]{36}"))
            throw new IllegalArgumentException("事件 ID 无效");
        MemoryExternalRequest record = requests.selectById(eventId);
        if (record == null
                || !Objects.equals(record.agentId, agentId)
                || !Objects.equals(record.libraryId, libraryId)
                || !record.subjectRef.equals(hash(libraryId + "\n" + entity))) throw denied();
        List<MemoryTask> eventTasks = eventTasks(record, entity, allowed);
        if (retry) {
            boolean retried = false;
            for (MemoryTask task : eventTasks)
                if ("FAILED".equals(task.status)) {
                    memory.retryTask(libraryId, task.id);
                    retried = true;
                }
            if (!retried) throw new MemoryConflictException("没有可重试的失败任务");
        }
        return eventView(record, entity, allowed);
    }

    /**
     * 按当前实体和智能体授权的规则查询有效长期记忆。
     * 先按记忆库和实体精确过滤，再排除无权访问、非 ACTIVE、过期或关键词不匹配的条目。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 要查询的记忆库标识
     * @param input 包含实体标识、可选 keyword 和 limit 的请求数据
     * @return 符合条件的条目及事件日期，最多返回请求指定的数量
     */
    public List<Map<String, Object>> search(long agentId, long libraryId, JsonNode input) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, false);
        String keyword = optional(input, "keyword", 1000).toLowerCase(Locale.ROOT);
        int limit = input.path("limit").asInt(20);
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("查询数量应在 1 至 100 之间");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        // 实体标识按二进制比较，防止数据库默认排序规则忽略大小写造成跨实体读取。
        for (MemoryEntry item :
                entries.selectList(
                        new QueryWrapper<MemoryEntry>()
                                .eq("library_id", libraryId)
                                .apply("CAST(user_key AS BINARY) = CAST({0} AS BINARY)", entity)
                                .orderByDesc("id")
                                .last("LIMIT 5000"))) {
            MemoryDetail detail = details.selectById(item.id);
            if (!visible(detail, allowed)
                    || !"ACTIVE".equals(detail.status)
                    || (detail.expiresAt != null && !detail.expiresAt.isAfter(LocalDateTime.now())))
                continue;
            if (!keyword.isEmpty()
                    && !item.content.toLowerCase(Locale.ROOT).contains(keyword)
                    && !text(detail.fieldName).toLowerCase(Locale.ROOT).contains(keyword)) continue;
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("entryId", String.valueOf(item.id));
            row.put("ruleId", String.valueOf(detail.ruleId));
            row.put("type", detail.type);
            row.put("fieldCode", text(detail.fieldCode));
            row.put("fieldName", text(detail.fieldName));
            row.put("content", item.content);
            row.put("eventTime", text(detail.eventTime));
            row.put("eventState", text(detail.eventState));
            row.put("capturedAt", detail.capturedAt);
            row.put("expiresAt", detail.expiresAt);
            MemoryEventMeta event = eventMetadata.selectById(item.id);
            row.put("eventStartDate", event == null ? null : event.startDate);
            row.put("eventEndDate", event == null ? null : event.endDate);
            result.add(row);
            if (result.size() >= limit) break;
        }
        return result;
    }

    /**
     * 在验证记忆库、实体和规则写权限后，更新指定记忆条目。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 目标记忆库标识
     * @param entryId 待更新条目标识
     * @param input 当前实体标识和要修改的字段
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void update(long agentId, long libraryId, long entryId, JsonNode input) {
        authorizedEntry(agentId, libraryId, entryId, input);
        memory.updateEntry(libraryId, entryId, input);
    }

    /**
     * 在验证记忆库、实体和规则写权限后，删除指定记忆条目及关联内容。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 目标记忆库标识
     * @param entryId 待删除条目标识
     * @param input 包含当前实体标识的请求数据
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(long agentId, long libraryId, long entryId, JsonNode input) {
        authorizedEntry(agentId, libraryId, entryId, input);
        memory.deleteEntry(libraryId, entryId);
    }

    /**
     * 请求整体遗忘当前实体在指定记忆库中的记忆。
     * 实际清理由记忆服务再次核对规则覆盖范围后执行。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 目标记忆库标识
     * @param input 包含当前实体标识的请求数据
     * @return 受影响的记忆条目数
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int forget(long agentId, long libraryId, JsonNode input) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, true);
        return memory.forgetExternal(libraryId, entity, allowed);
    }

    /**
     * 查询对话创建的记忆抽取任务状态，并核对智能体、记忆库、实体和规则归属。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 任务所属记忆库标识
     * @param taskId 抽取任务标识
     * @param input 包含当前实体标识的请求数据
     * @return 任务状态、结果数、错误编码和更新时间
     */
    public Map<String, Object> task(long agentId, long libraryId, long taskId, JsonNode input) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, false);
        MemoryTask task = tasks.selectById(taskId);
        if (task == null || !Objects.equals(task.agentId, agentId) || !Objects.equals(task.libraryId, libraryId)
                || !Objects.equals(task.userKey, entity) || !allowed.contains(task.ruleId)) throw denied();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("taskId", task.id); result.put("status", task.status); result.put("resultCount", task.resultCount);
        result.put("errorCode", task.errorCode == null ? "" : task.errorCode); result.put("updatedAt", task.updatedAt);
        return result;
    }

    /**
     * 在更新或删除前验证条目属于请求的记忆库、实体和智能体可写规则。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 请求的记忆库标识
     * @param entryId 待操作条目标识
     * @param input 包含当前实体标识的请求数据
     * @throws MemoryAccessDeniedException 条目不存在或不在授权范围时抛出
     */
    private void authorizedEntry(long agentId, long libraryId, long entryId, JsonNode input) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, true);
        MemoryEntry entry = entries.selectById(entryId);
        MemoryDetail detail = details.selectById(entryId);
        if (entry == null
                || !Objects.equals(entry.libraryId, libraryId)
                || !Objects.equals(entry.userKey, entity)
                || !visible(detail, allowed)) throw denied();
    }

    /**
     * 判断条目是否属于授权规则；画像条目还要求字段仍在规则定义中。
     *
     * @param detail 条目的类型、规则和画像字段信息
     * @param allowed 当前智能体挂载允许访问的规则标识集合
     * @return 条目可在当前规则范围内访问时为 true
     */
    private boolean visible(MemoryDetail detail, Set<Long> allowed) {
        if (detail == null || detail.ruleId == null || !allowed.contains(detail.ruleId))
            return false;
        if (!"PROFILE".equals(detail.type)) return true;
        MemoryRule rule = rules.selectById(detail.ruleId);
        if (rule == null) return false;
        for (JsonNode field : parse(rule.fieldsJson))
            if (field.path("code").asText().equals(detail.fieldCode)) return true;
        return false;
    }

    /**
     * 计算智能体对目标记忆库可使用的规则集合。
     * 必须存在对应挂载，写操作还要求 READ_WRITE；没有显式挂载时兼容旧版默认记忆库。
     *
     * @param agentId 当前智能体标识
     * @param libraryId 请求访问的记忆库标识
     * @param write 是否要求写入权限
     * @return 挂载规则与目标库现有规则的交集；挂载未指定规则时包含该库全部规则
     * @throws MemoryAccessDeniedException 智能体、挂载或授权规则不满足要求时抛出
     */
    private Set<Long> allowedRules(long agentId, long libraryId, boolean write) {
        Agent agent = agents.selectById(agentId);
        if (agent == null) throw denied();
        List<MemoryMount> all =
                mounts.selectList(new QueryWrapper<MemoryMount>().eq("agent_id", agentId));
        MemoryMount binding = null;
        for (MemoryMount item : all) if (Objects.equals(item.libraryId, libraryId)) binding = item;
        if (binding == null && all.isEmpty() && Objects.equals(agent.memoryLibraryId, libraryId)) {
            binding = new MemoryMount();
            binding.libraryId = libraryId;
            binding.accessMode = "READ_WRITE";
            binding.ruleIdsJson = "[]";
        }
        if (binding == null || (write && !"READ_WRITE".equals(binding.accessMode))) throw denied();
        JsonNode selected = parse(binding.ruleIdsJson);
        Set<Long> result = new LinkedHashSet<Long>();
        for (MemoryRule rule :
                rules.selectList(new QueryWrapper<MemoryRule>().eq("library_id", libraryId))) {
            boolean permitted = selected.isEmpty();
            for (JsonNode id : selected) if (id.asLong() == rule.id) permitted = true;
            if (permitted) result.add(rule.id);
        }
        if (result.isEmpty()) throw denied();
        return result;
    }

    /**
     * 校验第三方直接提交的记忆候选是否符合指定规则。
     * 画像必须使用规则中已有的字段，技能必须提供名称，事件状态仅接受约定值。
     *
     * @param rule 当前授权的记忆抽取规则
     * @param input 包含类型、内容以及对应类型扩展字段的 JSON 数据
     * @throws IllegalArgumentException 类型、内容、画像字段或事件状态无效时抛出
     */
    private void validateCandidate(MemoryRule rule, JsonNode input) {
        if (rule == null) throw denied();
        String type = required(input, "type", 16);
        required(input, "content", 1000);
        if ("FACT".equals(rule.type) && !List.of("FACT", "EVENT").contains(type))
            throw new IllegalArgumentException("记忆类型与规则不匹配");
        if (!"FACT".equals(rule.type) && !rule.type.equals(type))
            throw new IllegalArgumentException("记忆类型与规则不匹配");
        if ("PROFILE".equals(type)) {
            String code = required(input, "fieldCode", 64);
            boolean found = false;
            for (JsonNode field : parse(rule.fieldsJson))
                if (code.equals(field.path("code").asText())) found = true;
            if (!found) throw new IllegalArgumentException("画像字段不在当前规则中");
        }
        if ("SKILL".equals(type)) required(input, "skillName", 64);
        if ("EVENT".equals(type)) {
            optional(input, "eventTime", 80);
            String state = input.path("eventState").asText("UNKNOWN");
            if (!List.of("PLANNED", "DONE", "CANCELLED", "UNKNOWN").contains(state))
                throw new IllegalArgumentException("事件状态无效");
        }
    }

    /**
     * 创建或保存记忆外部服务Impl操作，并返回操作结果。
     * @param agent 智能体配置。
     * @param library 库数值。
     * @param subject 记忆主体。
     * @param keyHash 键摘要文本值。
     * @param payload payload文本值。
     * @return 返回本次处理得到的记忆外部服务Impl操作对象或结果。
     */
    private Begin begin(long agent, long library, String subject, String keyHash, String payload) {
        MemoryExternalRequest existing = find(agent, library, subject, keyHash);
        if (existing != null) return same(existing, payload);
        MemoryExternalRequest item = new MemoryExternalRequest();
        item.id = UUID.randomUUID().toString();
        item.agentId = agent;
        item.libraryId = library;
        item.subjectRef = subject;
        item.idempotencyHash = keyHash;
        item.payloadHash = payload;
        item.status = "PROCESSING";
        item.resultCount = 0;
        item.createdAt = LocalDateTime.now();
        try {
            requests.insert(item);
            return new Begin(item, true);
        } catch (DuplicateKeyException duplicate) {
            existing = find(agent, library, subject, keyHash);
            if (existing == null) throw duplicate;
            return same(existing, payload);
        }
    }

    /**
     * 根据智能体、记忆库、实体引用和幂等键摘要锁定已有外部请求记录。
     *
     * @param agent 智能体标识
     * @param library 记忆库标识
     * @param subject 隔离后的实体引用
     * @param keyHash 幂等键摘要
     * @return 已有请求记录；不存在时为 null
     */
    private MemoryExternalRequest find(long agent, long library, String subject, String keyHash) {
        return requests.selectOne(
                new QueryWrapper<MemoryExternalRequest>()
                        .eq("agent_id", agent)
                        .eq("library_id", library)
                        .eq("subject_ref", subject)
                        .eq("idempotency_hash", keyHash)
                        .last("FOR UPDATE"));
    }

    /**
     * 对同一幂等键的重复请求比较内容摘要，相同才复用已有记录。
     *
     * @param item 已有的外部记忆请求
     * @param payload 本次请求内容的摘要
     * @return 包含已有记录且 created=false 的结果
     * @throws MemoryConflictException 同一幂等键对应不同请求内容时抛出
     */
    private Begin same(MemoryExternalRequest item, String payload) {
        if (!item.payloadHash.equals(payload)) throw new MemoryConflictException("幂等键已用于不同的请求内容");
        return new Begin(item, false);
    }

    /**
     * 查询外部事件关联的抽取任务，限制智能体、记忆库和实体，并检查每条任务的规则授权。
     *
     * @param request 已保存的外部记忆请求记录
     * @param entity 当前接入范围内的实体标识
     * @param allowed 当前凭据允许访问的规则标识集合
     * @return 归属和规则均匹配的任务列表
     */
    private List<MemoryTask> eventTasks(
            MemoryExternalRequest request, String entity, Set<Long> allowed) {
        List<MemoryTask> result =
                tasks.selectList(
                        new QueryWrapper<MemoryTask>()
                                .eq("source_id", request.id)
                                .eq("agent_id", request.agentId)
                                .eq("library_id", request.libraryId)
                                .apply("CAST(user_key AS BINARY) = CAST({0} AS BINARY)", entity));
        for (MemoryTask task : result) if (!allowed.contains(task.ruleId)) throw denied();
        return result;
    }

    /**
     * 汇总外部事件及其抽取任务状态，计算已创建条目数。
     * 存在运行中任务时继续显示 ACCEPTED；结束后根据失败、取消及结果数量确定最终状态。
     *
     * @param record 已保存的外部记忆请求记录
     * @param entity 当前接入范围内的实体标识
     * @param allowed 当前凭据允许访问的规则标识集合
     * @return 事件标识、汇总状态、创建条目数和创建时间
     */
    private Map<String, Object> eventView(
            MemoryExternalRequest record, String entity, Set<Long> allowed) {
        String status = record.status;
        int count = record.resultCount == null ? 0 : record.resultCount;
        if ("ACCEPTED".equals(status)) {
            List<MemoryTask> items = eventTasks(record, entity, allowed);
            boolean working = false;
            boolean failed = false;
            boolean cancelled = false;
            count = 0;
            for (MemoryTask item : items) {
                if (List.of("PENDING", "RUNNING", "RETRY").contains(item.status)) working = true;
                if ("FAILED".equals(item.status)) failed = true;
                if ("CANCELLED".equals(item.status) || "EXPIRED".equals(item.status))
                    cancelled = true;
                count += item.resultCount == null ? 0 : item.resultCount;
            }
            status =
                    working
                            ? "ACCEPTED"
                            : failed
                                    ? "FAILED"
                                    : cancelled
                                            ? "CANCELLED"
                                            : count > 0 ? "COMPLETED" : "COMPLETED_EMPTY";
        }
        return Map.of(
                "eventId",
                record.id,
                "status",
                status,
                "createdCount",
                count,
                "createdAt",
                record.createdAt);
    }

    /**
     * 将请求内容转换为字段顺序稳定的 JSON 字符串，用于计算幂等内容摘要。
     *
     * @param node 请求 JSON 节点
     * @return 对象字段按名称排序后的 JSON 文本
     */
    private String canonical(JsonNode node) {
        try {
            return json.writeValueAsString(canonicalValue(node));
        } catch (Exception error) {
            throw new IllegalArgumentException("请求内容格式无效");
        }
    }

    /**
     * 递归规范化 JSON：对象字段按名称排序，数组保持原顺序，基本值保持原值。
     *
     * @param node 待规范化的 JSON 节点
     * @return 可用于稳定序列化的映射、列表或基本值
     */
    private Object canonicalValue(JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> result = new TreeMap<String, Object>();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                result.put(field.getKey(), canonicalValue(field.getValue()));
            }
            return result;
        }
        if (node.isArray()) {
            List<Object> result = new ArrayList<Object>();
            for (JsonNode item : node) result.add(canonicalValue(item));
            return result;
        }
        return json.convertValue(node, Object.class);
    }

    /**
     * 计算幂等键或请求内容的摘要，用于识别重复请求。
     *
     * @param text 需要计算摘要的文本
     * @return SHA-256 十六进制摘要
     */
    private String hash(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("无法计算请求摘要", error);
        }
    }

    /**
     * 解析保存的记忆配置 JSON，值为 null 时按空数组处理。
     *
     * @param text 已保存的 JSON 文本
     * @return 解析后的 JSON 节点
     */
    private JsonNode parse(String text) {
        try {
            return json.readTree(text == null ? "[]" : text);
        } catch (Exception error) {
            throw new IllegalStateException("记忆配置格式错误");
        }
    }

    /**
     * 从请求中读取并校验长期记忆实体标识。
     *
     * @param input 包含 entityId 的请求 JSON
     * @return 经格式校验的实体标识
     */
    private String entity(JsonNode input) {
        return MemoryEntityId.require(input.path("entityId").asText(""));
    }

    /**
     * 读取并去除首尾空白的必填文本，拒绝空值和超长值。
     *
     * @param input 请求 JSON 数据
     * @param name 字段名称
     * @param max 最大字符数
     * @return 非空的规范化文本
     */
    private String required(JsonNode input, String name, int max) {
        String value = optional(input, name, max);
        if (value.isBlank()) throw new IllegalArgumentException(name + "不能为空");
        return value;
    }

    /**
     * 读取可选文本并去除首尾空白，缺失时返回空字符串，超长时拒绝。
     *
     * @param input 请求 JSON 数据
     * @param name 字段名称
     * @param max 最大字符数
     * @return 规范化后的文本
     */
    private String optional(JsonNode input, String name, int max) {
        String value = input.path(name).asText("").trim();
        if (value.length() > max) throw new IllegalArgumentException(name + "长度超出限制");
        return value;
    }

    /**
     * 将可空字符串转换为非空字符串。
     *
     * @param value 原始字符串
     * @return 原字符串；null 时为空字符串
     */
    private String text(String value) {
        return value == null ? "" : value;
    }

    /**
     * 将 JSON 节点中的十进制正整数标识转换为 long。
     *
     * @param value 包含标识的 JSON 节点
     * @param name 字段名称，用于错误提示
     * @return 校验后的正整数标识
     */
    private long identifier(JsonNode value, String name) {
        try {
            String id = value.asText("");
            if (!id.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(id);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException(name + "无效");
        }
    }

    /**
     * 创建统一的外部记忆访问拒绝异常，避免暴露未授权资源详情。
     *
     * @return 记忆库、规则或实体不在授权范围内的异常
     */
    private MemoryAccessDeniedException denied() {
        return new MemoryAccessDeniedException("智能体未获该记忆库、规则或实体的访问权限");
    }

    /**
     * 幂等请求开始时的记录与创建状态。
     *
     * @param request 新建或复用的外部请求记录
     * @param created true 表示本次新建，false 表示复用同内容的已有记录
     */
    private record Begin(MemoryExternalRequest request, boolean created) {}
}
