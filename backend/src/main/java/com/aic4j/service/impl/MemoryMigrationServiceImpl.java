package com.aic4j.service.impl;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ConsoleAccessDeniedException;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.service.MemoryMigrationService;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/** 原始记忆仅复制到经管理员核对的目标，源记录始终保留。 */
@Service
public class MemoryMigrationServiceImpl implements MemoryMigrationService {
    private static final long LEGACY_TENANT = 1L;
    private final TenantMapper tenants;
    private final LegacyMemoryMapper legacy;
    private final MemoryEntryMapper entries;
    private final MemoryLibraryMapper libraries;
    private final MemoryRuleMapper rules;
    private final MemoryDetailMapper details;
    private final MemoryEventMetaMapper events;
    private final MemoryDeferredChangeMapper deferred;
    private final MemoryHistoryMapper histories;
    private final MemoryHistoryEventMapper historyEvents;
    private final MemoryAuditMapper audits;
    private final MemoryMigrationMapper migrations;
    private final AccessKeyMapper keys;
    private final AccessKeyScopeMapper scopes;
    private final AgentMapper agents;
    private final MemoryMountMapper mounts;
    private final ExternalSubjectMapper subjectRows;
    private final ExternalSubjectService subjects;
    private final MemoryManagementServiceImpl memory;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;
    private final PermissionService permissions;
    private final Object migrationLock = new Object();

    public MemoryMigrationServiceImpl(TenantMapper tenants, LegacyMemoryMapper legacy, MemoryEntryMapper entries,
            MemoryLibraryMapper libraries, MemoryRuleMapper rules, MemoryDetailMapper details,
            MemoryEventMetaMapper events, MemoryDeferredChangeMapper deferred, MemoryHistoryMapper histories,
            MemoryHistoryEventMapper historyEvents, MemoryAuditMapper audits, MemoryMigrationMapper migrations,
            AccessKeyMapper keys, AccessKeyScopeMapper scopes, AgentMapper agents, MemoryMountMapper mounts,
            ExternalSubjectMapper subjectRows, ExternalSubjectService subjects, MemoryManagementServiceImpl memory,
            TransactionTemplate transactions, ObjectMapper json, PermissionService permissions) {
        this.tenants = tenants; this.legacy = legacy; this.entries = entries; this.libraries = libraries;
        this.rules = rules; this.details = details; this.events = events; this.deferred = deferred;
        this.histories = histories; this.historyEvents = historyEvents; this.audits = audits;
        this.migrations = migrations; this.keys = keys; this.scopes = scopes; this.agents = agents;
        this.mounts = mounts; this.subjectRows = subjectRows; this.subjects = subjects;
        this.memory = memory; this.transactions = transactions; this.json = json; this.permissions = permissions;
    }

    public Map<String, Object> legacy(int page, int pageSize) {
        requirePlatform("read");
        int size = Math.max(1, Math.min(100, pageSize));
        int current = Math.max(1, Math.min(1000000, page));
        try {
            TenantContext.set(LEGACY_TENANT);
            List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
            for (MemoryEntry item : legacy.selectLegacy((long) (current - 1) * size, size)) {
                MemoryDetail detail = details.selectById(item.id);
                MemoryLibrary library = libraries.selectById(item.libraryId);
                MemoryRule rule = detail == null || detail.ruleId == null ? null : rules.selectById(detail.ruleId);
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("entryId", item.id); row.put("libraryId", item.libraryId);
                row.put("libraryName", library == null ? "记忆库不存在" : library.name);
                row.put("sourceEntity", item.userKey); row.put("content", item.content);
                row.put("type", detail == null ? "未分类" : detail.type);
                row.put("status", detail == null ? "无详情" : detail.status);
                row.put("ruleName", rule == null ? "无规则" : rule.name);
                row.put("ruleType", rule == null ? "" : rule.type);
                row.put("fieldCode", detail == null || detail.fieldCode == null ? "" : detail.fieldCode);
                result.add(row);
            }
            return Map.of("list", result, "total", legacy.countLegacy(), "page", current, "pageSize", size);
        } finally { TenantContext.set(0); }
    }

    public Map<String, Object> targets(long tenantId) {
        requirePlatform("read"); requireTenant(tenantId);
        try {
            TenantContext.set(tenantId);
            List<Map<String, Object>> libraryViews = new ArrayList<Map<String, Object>>();
            for (MemoryLibrary library : libraries.selectList(new QueryWrapper<MemoryLibrary>().orderByAsc("id"))) {
                List<Map<String, Object>> ruleViews = new ArrayList<Map<String, Object>>();
                for (MemoryRule rule : rules.selectList(new QueryWrapper<MemoryRule>().eq("library_id", library.id).orderByAsc("id"))) {
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("id", rule.id); item.put("name", rule.name); item.put("type", rule.type);
                    item.put("fields", array(rule.fieldsJson)); ruleViews.add(item);
                }
                libraryViews.add(Map.of("id", library.id, "name", library.name, "rules", ruleViews));
            }
            List<Map<String, Object>> keyViews = new ArrayList<Map<String, Object>>();
            for (AccessKey key : keys.selectList(new QueryWrapper<AccessKey>().eq("enabled", true).orderByAsc("id"))) {
                Agent agent = agents.selectById(key.agentId);
                if (agent == null) continue;
                keyViews.add(Map.of("id", key.id, "name", key.name, "agentId", agent.id, "agentName", agent.name));
            }
            return Map.of("libraries", libraryViews, "keys", keyViews);
        } finally { TenantContext.set(0); }
    }

    public Map<String, Object> preview(Plan plan) {
        requirePlatform("read"); validatePlan(plan);
        try {
            Snapshot source = source(plan.sourceEntryId(), false);
            Target target = target(plan, source);
            MemoryMigration existing = existing(plan, target.subject);
            if (existing == null) checkCollision(source, target);
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("sourceEntryId", source.entry.id); result.put("sourceLibrary", source.library.name);
            result.put("sourceEntity", source.entry.userKey); result.put("content", source.entry.content);
            result.put("type", source.detail.type); result.put("status", source.detail.status);
            result.put("targetTenant", target.tenant.name); result.put("targetLibrary", target.library.name);
            result.put("targetRule", target.rule.name); result.put("targetAccess", target.key.name);
            result.put("targetEntity", plan.externalId()); result.put("historyCount", source.history.size());
            result.put("fingerprint", fingerprint(source)); result.put("alreadyMigrated", existing != null);
            return result;
        } finally { TenantContext.set(0); }
    }

    public Map<String, Object> migrate(final Plan plan) {
        final ConsoleIdentity actor = requirePlatform("write"); validatePlan(plan);
        if (plan.fingerprint() == null || !plan.fingerprint().matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("请先预览并核对迁移内容");
        try {
            Snapshot initial = source(plan.sourceEntryId(), false);
            Target destination = target(plan, initial);
            synchronized (migrationLock) {
              synchronized (memory.subjectLock(initial.entry.libraryId, initial.entry.userKey)) {
                synchronized (memory.subjectLock(destination.library.id, destination.subject)) {
                    return transactions.execute(new TransactionCallback<Map<String, Object>>() {
                        public Map<String, Object> doInTransaction(org.springframework.transaction.TransactionStatus status) {
                            Snapshot current = source(plan.sourceEntryId(), true);
                            if (!fingerprint(current).equals(plan.fingerprint()))
                                throw new IllegalArgumentException("原记忆已变化，请重新预览");
                            Target target = target(plan, current);
                            MemoryMigration existing = existing(plan, target.subject);
                            if (existing != null) return Map.of("alreadyMigrated", true, "targetEntryId", existing.targetEntryId);
                            checkCollision(current, target);
                            TenantContext.set(plan.targetTenantId());
                            String subject = subjects.scoped(target.scopeId, plan.externalId());
                            MemoryEntry copy = new MemoryEntry(); copy.libraryId = target.library.id;
                            copy.userKey = subject; copy.content = current.entry.content; entries.insert(copy);
                            copyDetails(current, target, copy.id);
                            MemoryMigration record = new MemoryMigration(); record.sourceEntryId = current.entry.id;
                            record.targetTenantId = plan.targetTenantId(); record.targetLibraryId = target.library.id;
                            record.targetEntryId = copy.id; record.targetSubject = subject;
                            record.operatorId = actor.userId(); record.createdAt = LocalDateTime.now(); migrations.insert(record);
                            MemoryAudit audit = new MemoryAudit(); audit.libraryId = target.library.id; audit.entryId = copy.id;
                            audit.ruleId = target.rule.id; audit.subjectRef = hash(target.library.id + "\n" + subject);
                            audit.agentId = target.agent.id; audit.sourceId = "migration:" + record.id;
                            audit.type = current.detail.type; audit.action = "MIGRATE"; audit.afterStatus = current.detail.status;
                            audit.actorKind = "PLATFORM"; audit.createdAt = LocalDateTime.now(); audits.insert(audit);
                            return Map.of("alreadyMigrated", false, "targetEntryId", copy.id, "migrationId", record.id);
                        }
                    });
                }
              }
            }
        } finally { TenantContext.set(0); }
    }

    private Snapshot source(long entryId, boolean lock) {
        TenantContext.set(LEGACY_TENANT);
        QueryWrapper<MemoryEntry> query = new QueryWrapper<MemoryEntry>().eq("id", entryId);
        if (lock) query.last("FOR UPDATE");
        MemoryEntry item = entries.selectOne(query);
        if (item == null || subjectRows.selectById(item.userKey) != null)
            throw new IllegalArgumentException("原始记忆不存在或已经是第三方命名空间数据");
        MemoryLibrary library = libraries.selectById(item.libraryId);
        MemoryDetail detail = details.selectById(item.id);
        MemoryRule rule = detail == null || detail.ruleId == null ? null : rules.selectById(detail.ruleId);
        if (library == null || detail == null || rule == null || !Objects.equals(rule.libraryId, item.libraryId))
            throw new IllegalArgumentException("原记忆缺少库、详情或规则，请先在原租户核对");
        Snapshot result = new Snapshot(); result.entry = item; result.library = library; result.detail = detail;
        result.rule = rule; result.event = events.selectById(item.id); result.deferred = deferred.selectById(item.id);
        result.history = histories.selectList(new QueryWrapper<MemoryHistory>().eq("library_id", item.libraryId)
                .eq("entry_id", item.id).orderByAsc("id"));
        result.historyEvents = new LinkedHashMap<Long, MemoryHistoryEvent>();
        for (MemoryHistory history : result.history) {
            MemoryHistoryEvent extra = historyEvents.selectById(history.id);
            if (extra != null) result.historyEvents.put(history.id, extra);
        }
        return result;
    }

    private Target target(Plan plan, Snapshot source) {
        Tenant tenant = requireTenant(plan.targetTenantId()); TenantContext.set(tenant.id);
        MemoryLibrary library = libraries.selectById(plan.targetLibraryId());
        MemoryRule rule = rules.selectById(plan.targetRuleId());
        AccessKey key = keys.selectById(plan.accessKeyId());
        if (library == null || rule == null || !Objects.equals(rule.libraryId, library.id)
                || key == null || !Boolean.TRUE.equals(key.enabled))
            throw new IllegalArgumentException("目标记忆库、规则或接入凭据不存在");
        Agent agent = agents.selectById(key.agentId);
        if (agent == null || !Objects.equals(source.rule.type, rule.type))
            throw new IllegalArgumentException("目标智能体不存在或目标规则类型与原规则不一致");
        if ("PROFILE".equals(source.detail.type)) {
            boolean found = false;
            for (JsonNode field : array(rule.fieldsJson))
                if (Objects.equals(source.detail.fieldCode, field.path("code").asText())) found = true;
            if (!found) throw new IllegalArgumentException("目标画像规则缺少原记忆的字段编码");
        }
        List<MemoryMount> bindings = mounts.selectList(new QueryWrapper<MemoryMount>().eq("agent_id", agent.id));
        MemoryMount chosen = null;
        for (MemoryMount binding : bindings) if (Objects.equals(binding.libraryId, library.id)) chosen = binding;
        if (chosen == null && bindings.isEmpty() && Objects.equals(agent.memoryLibraryId, library.id)) {
            chosen = new MemoryMount(); chosen.ruleIdsJson = "[]";
        }
        if (chosen == null) throw new IllegalArgumentException("接入凭据对应的智能体未挂载目标记忆库");
        JsonNode selected = array(chosen.ruleIdsJson); boolean permitted = selected.isEmpty();
        for (JsonNode id : selected) if (id.asLong() == rule.id) permitted = true;
        if (!permitted) throw new IllegalArgumentException("目标智能体未获选中规则的访问权限");
        AccessKeyScope relation = scopes.selectById(key.id);
        long scopeId = relation == null ? key.id : relation.scopeId;
        Target result = new Target(); result.tenant = tenant; result.library = library; result.rule = rule;
        result.agent = agent; result.key = key; result.scopeId = scopeId;
        result.subject = subjects.preview(scopeId, plan.externalId()); return result;
    }

    private void checkCollision(Snapshot source, Target target) {
        TenantContext.set(target.tenant.id);
        for (MemoryEntry item : entries.selectList(new QueryWrapper<MemoryEntry>()
                .eq("library_id", target.library.id).apply("CAST(user_key AS BINARY) = CAST({0} AS BINARY)", target.subject))) {
            MemoryDetail detail = details.selectById(item.id);
            if (detail == null) continue;
            if ("PROFILE".equals(source.detail.type) && "ACTIVE".equals(source.detail.status)
                    && "PROFILE".equals(detail.type) && "ACTIVE".equals(detail.status)
                    && Objects.equals(source.detail.fieldCode, detail.fieldCode))
                throw new IllegalArgumentException("目标实体已有相同字段的生效画像，请先核对冲突");
            if (Objects.equals(item.content, source.entry.content) && Objects.equals(detail.type, source.detail.type)
                    && Objects.equals(detail.status, source.detail.status) && Objects.equals(detail.ruleId, target.rule.id))
                throw new IllegalArgumentException("目标实体已有相同记忆，请先核对，未执行覆盖");
        }
    }

    private MemoryMigration existing(Plan plan, String subject) {
        return migrations.selectOne(new QueryWrapper<MemoryMigration>().eq("source_entry_id", plan.sourceEntryId())
                .eq("target_tenant_id", plan.targetTenantId()).eq("target_library_id", plan.targetLibraryId())
                .apply("CAST(target_subject AS BINARY) = CAST({0} AS BINARY)", subject));
    }

    private void copyDetails(Snapshot source, Target target, long id) {
        MemoryDetail copy = new MemoryDetail(); copy.id = id; copy.ruleId = target.rule.id; copy.agentId = target.agent.id;
        copy.sourceId = source.detail.sourceId; copy.type = source.detail.type; copy.fieldName = source.detail.fieldName;
        copy.fieldCode = source.detail.fieldCode; copy.status = source.detail.status; copy.eventTime = source.detail.eventTime;
        copy.eventState = source.detail.eventState; copy.capturedAt = source.detail.capturedAt;
        copy.expiresAt = source.detail.expiresAt; details.insert(copy);
        if (source.event != null) {
            MemoryEventMeta event = new MemoryEventMeta(); event.id = id; event.startDate = source.event.startDate;
            event.endDate = source.event.endDate; event.precisionName = source.event.precisionName;
            event.timezoneName = source.event.timezoneName; event.lastSourceAt = source.event.lastSourceAt;
            event.lastSourceTaskId = null; events.insert(event);
        }
        if (source.deferred != null) {
            MemoryDeferredChange pending = new MemoryDeferredChange(); pending.id = id;
            pending.operation = source.deferred.operation; pending.targetText = source.deferred.targetText; deferred.insert(pending);
        }
        for (MemoryHistory item : source.history) {
            MemoryHistory copied = new MemoryHistory(); copied.libraryId = target.library.id; copied.entryId = id;
            copied.operation = item.operation; copied.previousContent = item.previousContent;
            copied.previousEventTime = item.previousEventTime; copied.previousEventState = item.previousEventState;
            copied.sourceId = item.sourceId; copied.createdAt = item.createdAt; histories.insert(copied);
            MemoryHistoryEvent extra = source.historyEvents.get(item.id);
            if (extra != null) {
                MemoryHistoryEvent copiedEvent = new MemoryHistoryEvent(); copiedEvent.id = copied.id;
                copiedEvent.previousStartDate = extra.previousStartDate; copiedEvent.previousEndDate = extra.previousEndDate;
                historyEvents.insert(copiedEvent);
            }
        }
    }

    private String fingerprint(Snapshot source) {
        try {
            Map<String, Object> values = new LinkedHashMap<String, Object>();
            values.put("entry", source.entry); values.put("detail", source.detail); values.put("rule", source.rule);
            values.put("event", source.event); values.put("deferred", source.deferred);
            values.put("history", source.history); values.put("historyEvents", source.historyEvents);
            return hash(json.writeValueAsString(values));
        } catch (Exception error) { throw new IllegalStateException("无法校验原始记忆", error); }
    }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception error) { throw new IllegalStateException("无法校验记忆", error); }
    }
    private JsonNode array(String value) {
        try { JsonNode node = json.readTree(value == null || value.isBlank() ? "[]" : value); return node.isArray() ? node : json.createArrayNode(); }
        catch (Exception error) { throw new IllegalArgumentException("规则或挂载配置无效"); }
    }
    private Tenant requireTenant(long tenantId) {
        Tenant tenant = tenants.selectById(tenantId);
        if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) throw new IllegalArgumentException("目标租户不可用");
        return tenant;
    }
    private ConsoleIdentity requirePlatform(String action) {
        ConsoleIdentity actor = ConsoleContext.require();
        if (actor.subjectTenantId() != 0 || !permissions.effective(actor).contains("platform.migration." + action))
            throw new ConsoleAccessDeniedException("当前账号无权管理历史迁移");
        return actor;
    }
    private void validatePlan(Plan plan) {
        if (plan == null || plan.sourceEntryId() == null || plan.targetTenantId() == null
                || plan.targetLibraryId() == null || plan.targetRuleId() == null || plan.accessKeyId() == null)
            throw new IllegalArgumentException("请完整选择来源、目标租户、记忆库、规则和接入凭据");
        MemoryEntityId.require(plan.externalId());
    }
    private static class Snapshot {
        MemoryEntry entry; MemoryLibrary library; MemoryDetail detail; MemoryRule rule;
        MemoryEventMeta event; MemoryDeferredChange deferred; List<MemoryHistory> history;
        Map<Long, MemoryHistoryEvent> historyEvents;
    }
    private static class Target {
        Tenant tenant; MemoryLibrary library; MemoryRule rule; Agent agent; AccessKey key; long scopeId; String subject;
    }
}
