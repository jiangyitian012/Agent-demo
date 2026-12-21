package com.aic4j.service.impl;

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

/** 第三方只能操作授权智能体挂载的规则及请求中指定的实体。 */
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

    @Transactional
    public Map<String, Object> add(
            long agentId, long libraryId, String key, JsonNode input, boolean async) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, true);
        if (key == null || !key.matches("[\\x21-\\x7E]{1,128}"))
            throw new IllegalArgumentException("Idempotency-Key 必须是 1 至 128 个非空 ASCII 字符");
        List<Long> selected = new ArrayList<Long>();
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
        Begin begin = begin(agentId, libraryId, subject, hash(key), payload);
        MemoryExternalRequest record = begin.request();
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

    public List<Map<String, Object>> search(long agentId, long libraryId, JsonNode input) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, false);
        String keyword = optional(input, "keyword", 1000).toLowerCase(Locale.ROOT);
        int limit = input.path("limit").asInt(20);
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("查询数量应在 1 至 100 之间");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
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

    @Transactional
    public void update(long agentId, long libraryId, long entryId, JsonNode input) {
        authorizedEntry(agentId, libraryId, entryId, input);
        memory.updateEntry(libraryId, entryId, input);
    }

    @Transactional
    public void delete(long agentId, long libraryId, long entryId, JsonNode input) {
        authorizedEntry(agentId, libraryId, entryId, input);
        memory.deleteEntry(libraryId, entryId);
    }

    @Transactional
    public int forget(long agentId, long libraryId, JsonNode input) {
        String entity = entity(input);
        Set<Long> allowed = allowedRules(agentId, libraryId, true);
        return memory.forgetExternal(libraryId, entity, allowed);
    }

    /** 对话返回的记忆任务只能由相同接入方、智能体和实体查询。 */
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

    private MemoryExternalRequest find(long agent, long library, String subject, String keyHash) {
        return requests.selectOne(
                new QueryWrapper<MemoryExternalRequest>()
                        .eq("agent_id", agent)
                        .eq("library_id", library)
                        .eq("subject_ref", subject)
                        .eq("idempotency_hash", keyHash)
                        .last("FOR UPDATE"));
    }

    private Begin same(MemoryExternalRequest item, String payload) {
        if (!item.payloadHash.equals(payload)) throw new MemoryConflictException("幂等键已用于不同的请求内容");
        return new Begin(item, false);
    }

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

    private String canonical(JsonNode node) {
        try {
            return json.writeValueAsString(canonicalValue(node));
        } catch (Exception error) {
            throw new IllegalArgumentException("请求内容格式无效");
        }
    }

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

    private JsonNode parse(String text) {
        try {
            return json.readTree(text == null ? "[]" : text);
        } catch (Exception error) {
            throw new IllegalStateException("记忆配置格式错误");
        }
    }

    private String entity(JsonNode input) {
        return MemoryEntityId.require(input.path("entityId").asText(""));
    }

    private String required(JsonNode input, String name, int max) {
        String value = optional(input, name, max);
        if (value.isBlank()) throw new IllegalArgumentException(name + "不能为空");
        return value;
    }

    private String optional(JsonNode input, String name, int max) {
        String value = input.path(name).asText("").trim();
        if (value.length() > max) throw new IllegalArgumentException(name + "长度超出限制");
        return value;
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    private long identifier(JsonNode value, String name) {
        try {
            String id = value.asText("");
            if (!id.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(id);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException(name + "无效");
        }
    }

    private MemoryAccessDeniedException denied() {
        return new MemoryAccessDeniedException("智能体未获该记忆库、规则或实体的访问权限");
    }

    private record Begin(MemoryExternalRequest request, boolean created) {}
}
