package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.RagWindow;
import com.aic4j.entity.RagTableCell;
import com.aic4j.mapper.RagWindowMapper;
import com.aic4j.mapper.RagTableCellMapper;
import com.aic4j.service.RagTableService;
import com.fasterxml.jackson.databind.JsonNode;
import com.aic4j.entity.AccessKey;
import com.aic4j.entity.Agent;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.RagGrant;
import com.aic4j.entity.RagImportJob;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.DocumentMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.mapper.RagGrantMapper;
import com.aic4j.mapper.RagImportJobMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RagGrantService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 每次从凭据反查智能体绑定的知识库，只给自动导入的已发布版本授予访问权。
 * <p>历史非自动导入的正文保持原授权模型。新版本不继承旧授权，明细授权不能替代统计授权。
 */
@Service
public class RagGrantServiceImpl implements RagGrantService {
    private final AccessKeyMapper keys;
    private final AgentMapper agents;
    private final DocumentMapper documents;
    private final KnowledgeVersionMapper versions;
    private final RagImportJobMapper jobs;
    private final RagGrantMapper grants;
    private final RagWindowMapper windows;
    private final RagTableService tables;
    private final RagTableCellMapper cells;

    /** 注入已受租户拦截器保护的凭据、资源及授权访问接口。 */
    public RagGrantServiceImpl(AccessKeyMapper keys, AgentMapper agents, DocumentMapper documents,
            KnowledgeVersionMapper versions, RagImportJobMapper jobs, RagGrantMapper grants,
            RagWindowMapper windows, RagTableService tables, RagTableCellMapper cells) {
        this.windows = windows;
        this.tables = tables;
        this.cells = cells;
        this.keys = keys;
        this.agents = agents;
        this.documents = documents;
        this.versions = versions;
        this.jobs = jobs;
        this.grants = grants;
    }

    /** 以实际凭据解析绑定范围；缺失、停用和跨租户情况均拒绝。 */
    private long bound(long keyId, boolean lock) {
        QueryWrapper<AccessKey> query = new QueryWrapper<AccessKey>().eq("id", keyId).eq("enabled", true);
        if (lock) query.last("FOR UPDATE");
        AccessKey key = keys.selectOne(query);
        if (key == null) throw new IllegalArgumentException("接入凭据不可用");
        Agent agent = agents.selectById(key.agentId);
        if (agent == null) throw new IllegalArgumentException("凭据绑定的智能体不可用");
        return agent.knowledgeId == null ? 0L : agent.knowledgeId;
    }

    /** 返回当前知识库的自动导入版本，不依赖文件名和显示标题判断归属。 */
    private Set<Long> automatic(long knowledgeId) {
        Set<Long> ids = new LinkedHashSet<Long>();
        for (RagImportJob job : jobs.selectList(new QueryWrapper<RagImportJob>().select("version_id")
                .eq("knowledge_id", knowledgeId).isNotNull("version_id"))) ids.add(job.versionId);
        return ids;
    }

    /** 列出当前已发布且存在自动导入记录的文档版本。 */
    public List<Map<String, Object>> list(long keyId) {
        long knowledgeId = bound(keyId, false);
        if (knowledgeId == 0) return List.of();
        Set<Long> imported = automatic(knowledgeId);
        Map<Long, RagGrant> assigned = new HashMap<Long, RagGrant>();
        for (RagGrant row : grants.selectList(new QueryWrapper<RagGrant>().eq("key_id", keyId)))
            assigned.put(row.versionId, row);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        var limits = windows(keyId, knowledgeId);
        for (KnowledgeVersion version : versions.selectList(new QueryWrapper<KnowledgeVersion>()
                .eq("knowledge_id", knowledgeId).eq("publish_status", "PUBLISHED").orderByDesc("id"))) {
            if (!imported.contains(version.id)) continue;
            var document = documents.selectById(version.documentId);
            if (document == null) continue;
            RagGrant grant = assigned.get(version.id);
            var record = new java.util.LinkedHashMap<String, Object>();
            record.put("versionId", version.id);
            record.put("versionNo", version.versionNo);
            record.put("title", document.name);
            record.put("allowText", grant != null && Boolean.TRUE.equals(grant.allowText));
            record.put("allowStats", grant != null && Boolean.TRUE.equals(grant.allowStats));
            record.put("tables", tables.listTables(version.id));
            RagWindow limit = limits.get(version.id);
            if (limit != null) {
                record.put("window", Map.of("tableId", limit.tableId, "firstRow", limit.firstRow,
                        "lastRow", limit.lastRow, "columnIds", limit.columns(), "allowStats", limit.allowStats,
                        "allowGroup", limit.allowGroup, "allowRows", limit.allowRows));
            }
            rows.add(record);
        }
        return rows;
    }

    /**
     * 保存单版本授权前锁住凭据，校验知识库、版本和自动导入记录，防止并发插入和跨库授权。
     *
     * @param keyId 第三方接入凭据
     * @param versionId 当前发布版本
     * @param text 是否允许全文检索及表格原文
     * @param stats 是否允许结构化统计
     */
    @Transactional
    public void save(long keyId, long versionId, boolean text, boolean stats) {
        long knowledgeId = bound(keyId, true);
        KnowledgeVersion version = versions.selectById(versionId);
        if (version == null || !Long.valueOf(knowledgeId).equals(version.knowledgeId)
                || !"PUBLISHED".equals(version.publishStatus) || !automatic(knowledgeId).contains(versionId))
            throw new IllegalArgumentException("授权目标不可用");
        RagGrant grant = grants.selectOne(new QueryWrapper<RagGrant>().eq("key_id", keyId).eq("version_id", versionId));
        if (grant == null) {
            grant = new RagGrant();
            grant.tenantId = TenantContext.require();
            grant.keyId = keyId;
            grant.versionId = versionId;
        }
        // 每次保存完全覆盖上一次规则。受限模式由 restrict 在同一事务内重新写入。
        windows.delete(new QueryWrapper<RagWindow>().eq("key_id", keyId).eq("version_id", versionId));
        grant.allowText = text;
        grant.allowStats = stats;
        grant.updatedAt = LocalDateTime.now();
        grant.updatedBy = ConsoleContext.require().userId();
        if (grant.id == null) grants.insert(grant);
        else grants.updateById(grant);
    }

    /**
     * 在同一事务中关闭整版权限、验证表归属并保存精确范围。任何参数错误都会回滚旧授权。
     * <p>每个凭据在一个版本仅能选一张表及连续原始行号，字段主键由服务端反查，
     * 不接受前端声明的可靠性或可见行数。
     *
     * @param keyId 当前接入凭据
     * @param versionId 已发布版本
     * @param input 严格限定七个字段的规则
     */
    @Transactional
    public void restrict(long keyId, long versionId, JsonNode input) {
        if (!input.isObject() || input.size() != 7 || !input.path("columnIds").isArray()
                || input.path("columnIds").isEmpty() || input.path("columnIds").size() > 256
                || !input.path("allowRows").isBoolean() || !input.path("allowStats").isBoolean()
                || !input.path("allowGroup").isBoolean()) throw new IllegalArgumentException("行列授权参数不完整");
        var rule = new RagWindow();
        rule.keyId = keyId;
        rule.versionId = versionId;
        rule.tenantId = TenantContext.require();
        rule.tableId = positive(input.path("tableId"));
        long first = positive(input.path("firstRow"));
        long last = positive(input.path("lastRow"));
        if (last < first || last > 1048576) throw new IllegalArgumentException("授权原始行号范围无效");
        rule.firstRow = (int) first;
        rule.lastRow = (int) last;
        rule.allowRows = input.path("allowRows").booleanValue();
        rule.allowStats = input.path("allowStats").booleanValue();
        rule.allowGroup = input.path("allowGroup").booleanValue();
        if ((!rule.allowRows && !rule.allowStats) || (rule.allowGroup && !rule.allowStats))
            throw new IllegalArgumentException("请明确授予明细或统计，分组必须先授权统计");
        // 基础授权始终关闭。即使范围记录丢失，后续也只会拒绝访问。
        save(keyId, versionId, false, false);
        Set<Long> candidates = new LinkedHashSet<>();
        for (var sheet : tables.listTables(versionId)) {
            if (!rule.tableId.equals(sheet.get("tableId")) || !Boolean.TRUE.equals(sheet.get("complete"))
                    || Boolean.TRUE.equals(sheet.get("complexHeader"))
                    || first <= ((Number) sheet.get("headerRow")).longValue()) continue;
            for (var obj : (List<?>) sheet.get("columns")) {
                var column = (Map<?, ?>) obj;
                if (Boolean.TRUE.equals(column.get("reliable"))) candidates.add((Long) column.get("columnId"));
            }
        }
        Set<Long> selected = new LinkedHashSet<>();
        var names = new java.util.StringJoiner(",");
        for (JsonNode item : input.path("columnIds")) {
            long field = positive(item);
            if (!candidates.contains(field) || !selected.add(field)) throw new IllegalArgumentException("字段重复、不可靠或不属于授权表");
            names.add(String.valueOf(field));
        }
        rule.columnList = names.toString();
        Long anchor = selected.iterator().next();
        var range = new QueryWrapper<RagTableCell>().eq("table_id", rule.tableId).eq("column_id", anchor)
                .between("source_row", first, last);
        rule.rowCount = Math.toIntExact(cells.selectCount(range));
        // 校验范围两端真实存在。中间的空白行不纳入统计。
        if (rule.rowCount < 1 || cells.selectCount(new QueryWrapper<RagTableCell>()
                .eq("table_id", rule.tableId).eq("column_id", anchor).in("source_row", first, last))
                != (first == last ? 1L : 2L)) throw new IllegalArgumentException("起止行必须是当前表内的数据行");
        windows.insert(rule);
    }

    /** 拒绝负数、小数、数字字符串与整数溢出，避免授权边界被隐式转换。 */
    private long positive(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1)
            throw new IllegalArgumentException("表格、字段或行号格式无效");
        return value.longValue();
    }

    /** 仅在凭据仍绑定该知识库时返回作用于发布版本的范围。 */
    public Map<Long, RagWindow> windows(long keyId, long knowledgeId) {
        if (keyId <= 0 || knowledgeId <= 0 || bound(keyId, false) != knowledgeId) return Map.of();
        Map<Long, RagWindow> result = new HashMap<>();
        for (var row : windows.selectList(new QueryWrapper<RagWindow>().eq("key_id", keyId))) {
            var version = versions.selectById(row.versionId);
            if (version != null && version.knowledgeId == knowledgeId && "PUBLISHED".equals(version.publishStatus))
                result.put(row.versionId, row);
        }
        return result;
    }

    /**
     * 从实际凭据反查行列约束。调用者不能传版本、字段白名单、可见行数或工作区。
     * 查询快照内重新校验生效版本，拒绝访问未配置、已下线及跨租户的表。
     */
    @Transactional(readOnly = true, timeout = 30, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> query(long keyId, long tableId, JsonNode body) {
        for (var rule : windows(keyId, bound(keyId, false)).values()) {
            if (rule.tableId == tableId) return tables.restricted(rule, body);
        }
        throw new com.aic4j.service.ConsoleAccessDeniedException("当前凭据没有对应的行列授权");
    }

    /**
     * 筛选在检索之前完成。旧版资料沿用原有召回授权，统计必须存在单独的授权记录。
     *
     * @param keyId 服务端已认证的接入凭据
     * @param knowledgeId 本轮图绑定的知识库
     * @param stats 是否请求统计
     * @return 允许读取的发布版本标识
     */
    public Set<Long> allowed(long keyId, long knowledgeId, boolean stats) {
        if (keyId <= 0 || knowledgeId <= 0 || bound(keyId, false) != knowledgeId) return Set.of();
        // 先固定候选再检查自动导入归属，避免并发发布的新版本被当成旧版资料。
        List<KnowledgeVersion> candidates = versions.selectList(new QueryWrapper<KnowledgeVersion>().select("id")
                .eq("knowledge_id", knowledgeId).eq("publish_status", "PUBLISHED").orderByAsc("id"));
        Set<Long> imported = automatic(knowledgeId);
        Set<Long> permits = new LinkedHashSet<Long>();
        for (RagGrant grant : grants.selectList(new QueryWrapper<RagGrant>().eq("key_id", keyId)
                .eq(stats ? "allow_stats" : "allow_text", true))) permits.add(grant.versionId);
        Set<Long> visible = new LinkedHashSet<Long>();
        for (KnowledgeVersion version : candidates) {
            if (permits.contains(version.id) || (!stats && !imported.contains(version.id))) visible.add(version.id);
        }
        // 受限版本不能进入全文召回、重排或原文引用。统计只能经受限查询执行。
        for (var rule : windows(keyId, knowledgeId).values()) {
            visible.remove(rule.versionId);

        }
        return visible;
    }

    /** 将实际凭据和可见版本范围纳入会话标识，避免撤权后继承带原文的短期历史。 */
    public String scope(long keyId, long knowledgeId) {
        if (keyId <= 0 || knowledgeId <= 0) return "";
        // 每次替换授权都会写入新的记录号。范围收窄后不得恢复带旧值的 Redis 会话。
        var revisions = new java.util.TreeSet<Long>();
        for (var rule : windows(keyId, knowledgeId).values()) revisions.add(rule.id);
        // 兼顾整版授权被收回后又恢复的场景，防止再次继承旧授权期间的短期对话。
        var changes = new java.util.TreeMap<Long, LocalDateTime>();
        for (RagGrant item : grants.selectList(new QueryWrapper<RagGrant>().eq("key_id", keyId)))
            changes.put(item.id, item.updatedAt);
        String material = changes + "|" + revisions + "|" + keyId + "|" + knowledgeId + "|" + allowed(keyId, knowledgeId, false)
                + "|" + allowed(keyId, knowledgeId, true);
        return java.util.UUID.nameUUIDFromBytes(material.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }
}
