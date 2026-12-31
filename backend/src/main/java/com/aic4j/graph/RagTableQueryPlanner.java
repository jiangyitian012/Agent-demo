package com.aic4j.graph;

import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.RagWindow;
import com.aic4j.entity.RagTable;
import com.aic4j.entity.RagTableColumn;
import com.aic4j.entity.RagTableCell;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.mapper.RagTableColumnMapper;
import com.aic4j.mapper.RagTableMapper;
import com.aic4j.mapper.RagTableCellMapper;
import com.aic4j.model.KnowledgeTagFilter;
import com.aic4j.model.ModelCallContext;
import com.aic4j.service.RagTableService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 为图流程识别单字段等值计数与聚合问题，并调用完整表格统计。
 *
 * <p>只接受完整匹配的简单问题，例如“状态为CANCEL的行数”；复杂条件、字段歧义、
 * 未授权文档或不可靠数据不会被猜测为可执行查询。此类解析不生成任意 SQL。
 */
@Component
public class RagTableQueryPlanner {
    /** 只移除句首的礼貌用语与明确的表格指代，不删除筛选条件、来源名称或列名中的字符。 */
    private static final Pattern PREFIX = Pattern.compile(
            "^(?:请问|请统计|请计算|统计|计算)?\\s*(?:表格中|表格里|表中|全表中|整张表中)(?:的)?\\s*");
    /** 这些结尾只改变答案展示方式，不改变统计范围。其余分句原样交给完整匹配。 */
    private static final Pattern PRESENTATION = Pattern.compile(
            "[，,。]\\s*(?:不要抽样|不抽样|只给出数字|只返回数字|直接给出数字|只给结果|仅返回数字)[。！？?!\\s]*$");

    private static final Pattern COUNT = Pattern.compile(
            "^(?:请问|请统计|统计)?\\s*([^\\s，。！？?]{1,60}?)\\s*(?:等于|为)\\s*[\\\"“']?([A-Za-z0-9_-]{1,80})[\\\"”']?\\s*的?\\s*(?:行数|记录数|记录有多少行|有多少行|多少行|有多少条|多少条)[？?。！!]*$");
    /** 完整匹配字段和明确统计单位，禁止把省略的筛选条件解释为全表。 */
    private static final Pattern AGGREGATE = Pattern.compile(
            "^(?:请问|请统计|统计|请计算|计算)?\\s*([^\\s，。！？?]{1,60}?)\\s*的?\\s*(总和|合计|最大值|最小值|平均值|去重数|非空数)(?:是多少)?[？?。！!]*$");
    private static final Map<String, String> OPERATIONS = Map.of("总和", "SUM", "合计", "SUM",
            "最大值", "MAX", "最小值", "MIN", "平均值", "AVG", "去重数", "COUNT_DISTINCT", "非空数", "COUNT_VALUES");
    /**
     * 仅匹配完整的表格统计请求。此方法不读取任何资源，不代替租户、成员或文档授权。
     *
     * @param message 用户本轮原话
     * @return 明确请求单字段统计时为真
     */
    public static boolean explicitQuestion(String message) {
        if (message == null || message.length() > 500) return false;
        String question = statisticalText(message);
        return COUNT.matcher(question).matches() || AGGREGATE.matcher(question).matches();
    }

    /**
     * 路由识别和实际执行共享同一份原话处理规则，避免进入统计分支后拿“表格中金额”匹配“金额”。
     * <p>
     * 例如“请计算表格中金额的总和，不要抽样，直接给出数字”保留“金额的总和”。
     * 若用户附加“仅统计本月”，其含义会改变范围，绝不能忽略后按整表计算。
     *
     * @param message 已限制在 500 字符内的用户原话，禁止使用模型改写结果
     * @return 仅去掉语气词、表格指代和展示要求的短句
     */
    static String statisticalText(String message) {
        String value = PREFIX.matcher(message.strip()).replaceFirst("");
        // 最多接受两个展示要求，超出时保留剩余语句并拒绝不完整匹配。
        for (int index = 0; index < 2; index++) {
            Matcher trailing = PRESENTATION.matcher(value);
            if (!trailing.find()) break;
            value = value.substring(0, trailing.start()).stripTrailing();
        }
        return value;
    }

    private final RagTableMapper tables;
    private final RagTableColumnMapper columns;
    private final RagTableCellMapper cells;
    private final KnowledgeVersionMapper versions;
    private final KnowledgeDocumentMetaMapper documents;
    private final RagTableService query;
    private final ObjectMapper json;
    private final com.aic4j.service.RagGrantService grants;

    /**
     * 注入表格、版本、文档和受控查询服务。
     *
     * @param tables 结构化表格访问接口
     * @param columns 表格字段访问接口
     * @param cells 表格单元格访问接口
     * @param versions 知识版本访问接口
     * @param documents 文档元数据访问接口
     * @param query 受控表格统计服务
     * @param json 文档标签解析器
     */
    public RagTableQueryPlanner(RagTableMapper tables, RagTableColumnMapper columns, RagTableCellMapper cells,
            KnowledgeVersionMapper versions, KnowledgeDocumentMetaMapper documents,
            RagTableService query, ObjectMapper json, com.aic4j.service.RagGrantService grants) {
        this.grants = grants;
        this.tables = tables;
        this.columns = columns;
        this.cells = cells;
        this.versions = versions;
        this.documents = documents;
        this.query = query;
        this.json = json;
    }

    /**
     * 在智能体已授权的知识库范围内尝试执行单字段原值计数或聚合。
     *
     * @param knowledgeId 智能体本轮绑定且允许使用的知识库标识
     * @param message 用户本轮原话，不使用模型改写后的查询值
     * @return COMPLETE 携带统计证据；NOT_APPLICABLE 表示不属于受支持问题；
     *         UNAVAILABLE 表示存在字段歧义或数据无法可靠统计
     */
    @org.springframework.transaction.annotation.Transactional(readOnly = true, timeout = 30)
    public Map<String, Object> countIfUnambiguous(long knowledgeId, String message) {
        return countIfUnambiguous(knowledgeId, message, null);
    }

    /**
     * 在受信任的可访问版本集合中查找唯一字段，空集合明确表示未授权。
     *
     * @param knowledgeId 智能体已绑定的知识库
     * @param message 未改写的用户问题
     * @param permittedVersions 由实际凭据计算的统计授权范围，控制台传空引用
     * @return 统计证据或不可用状态
     */
    @org.springframework.transaction.annotation.Transactional(readOnly = true, timeout = 30)
    public Map<String, Object> countIfUnambiguous(long knowledgeId, String message, java.util.Set<Long> permittedVersions) {
        return plan(knowledgeId, message, permittedVersions, Map.of());
    }

    /**
     * 从图状态取可信凭据，在同一数据库快照内计算整版统计授权和独立行列限制。
     * <p>受限版本仅在同时携带规则时加入候选。授权收窄不能回退为整表查询。
     *
     * @param knowledgeId 智能体绑定的知识库
     * @param message 未改写的统计问题
     * @param keyId 凭据编号，零为控制台，无法解析的外部身份一律拒绝
     * @return 仅对授权快照计算的证据
     */
    @org.springframework.transaction.annotation.Transactional(readOnly = true, timeout = 30,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> planForAccess(long knowledgeId, String message, long keyId) {
        return planForAccess(knowledgeId, message, keyId, null);
    }

    /** 同时收紧到本轮明确引用的文档范围，不能用客户端的版本集合扩大服务端授权。 */
    @org.springframework.transaction.annotation.Transactional(readOnly = true, timeout = 30,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> planForAccess(long knowledgeId, String message, long keyId,
            java.util.Set<Long> selectedVersions) {
        if (keyId == 0) return plan(knowledgeId, message, selectedVersions, Map.of());
        var versions = new java.util.LinkedHashSet<>(grants.allowed(keyId, knowledgeId, true));
        var limits = grants.windows(keyId, knowledgeId);
        for (var rule : limits.values()) if (Boolean.TRUE.equals(rule.allowStats)) versions.add(rule.versionId);
        if (selectedVersions != null) versions.retainAll(selectedVersions);
        return plan(knowledgeId, message, versions, limits);
    }

    /** 先缩小到授权表和字段，再判断名称是否唯一，避免用隐藏字段干扰可见结果。 */
    private Map<String, Object> plan(long knowledgeId, String message, java.util.Set<Long> permittedVersions,
            Map<Long, RagWindow> limits) {
        if (knowledgeId <= 0 || message == null || message.length() > 500)
            return Map.of("status", "NOT_APPLICABLE");
        String question = statisticalText(message);
        Matcher match = COUNT.matcher(question);
        boolean count = match.matches();
        if (!count) {
            match = AGGREGATE.matcher(question);
            if (!match.matches()) return Map.of("status", "NOT_APPLICABLE");
        }
        String header = match.group(1);
        String value = match.group(2);
        if (permittedVersions != null && permittedVersions.isEmpty()) return Map.of("status", "UNAVAILABLE",
                "reason", "当前凭据没有可统计的文档版本");
        List<RagTable> candidates = tables.selectList(new QueryWrapper<RagTable>()
                .in(permittedVersions != null, "version_id", permittedVersions == null ? List.of() : permittedVersions)
                .eq("knowledge_id", knowledgeId).eq("complete", true)
                .orderByDesc("id").last("LIMIT 101"));
        if (candidates.size() > 100) return Map.of("status", "UNAVAILABLE", "reason", "匹配表格过多，无法确定统计范围");
        List<long[]> matches = new ArrayList<long[]>();
        for (RagTable table : candidates) {
            RagWindow rule = limits.get(table.versionId);
            if (rule != null && (!rule.tableId.equals(table.id) || !Boolean.TRUE.equals(rule.allowStats))) continue;
            KnowledgeVersion version = versions.selectById(table.versionId);
            KnowledgeDocumentMeta document = documents.selectById(table.documentId);
            if (version == null || document == null || !"PUBLISHED".equals(version.publishStatus)
                    || !Long.valueOf(version.id).equals(document.currentVersionId)
                    || !allowed(table.knowledgeId, document)) continue;
            for (RagTableColumn column : columns.selectList(new QueryWrapper<RagTableColumn>()
                    .eq("table_id", table.id).eq("header_text", header))) {
                if (!header.equals(column.headerText)) continue;
                if (rule != null && !rule.columns().contains(column.id)) continue;
                matches.add(new long[] {table.id, column.id, table.versionId});
            }
        }
        if (matches.isEmpty()) return Map.of("status", "NOT_APPLICABLE");
        if (matches.size() != 1) return Map.of("status", "UNAVAILABLE", "reason", "字段存在多个匹配表格，无法确定统计范围");
        try {
            long[] selected = matches.get(0);
            RagWindow window = limits.get(selected[2]);
            if (!count) return aggregate(selected, header, value, window);
            Map<String, Object> counted;
            if (window == null) counted = query.countExact(selected[0], selected[1], value);
            else {
                var request = json.createObjectNode().put("operation", "COUNT_ROWS").put("columnId", selected[1]);
                request.putArray("filters").addObject().put("columnId", selected[1]).put("op", "EQ").put("value", value);
                counted = query.restricted(window, request);
            }
            // 若其他单元格只是包含该值，可能是“编号 / 状态 / 时间”等复合内容，不能当成精确状态计数。
            long containing = cells.selectCount(new QueryWrapper<RagTableCell>()
                    .eq("table_id", matches.get(0)[0]).eq("column_id", matches.get(0)[1])
                    .between(window != null, "source_row", window == null ? 0 : window.firstRow,
                            window == null ? 0 : window.lastRow)
                    .apply("LOCATE({0},raw_value) > 0", value));
            if (containing > ((Number) counted.get("count")).longValue())
                return Map.of("status", "UNAVAILABLE", "reason", "字段含有复合内容，无法确认状态或编号的统计含义");
            Map<String, Object> evidence = new LinkedHashMap<String, Object>();
            evidence.put("title", counted.get("sheetName"));
            evidence.put("versionId", counted.get("versionId"));
            evidence.put("tableId", counted.get("tableId"));
            evidence.put("complete", true);
            evidence.put("comparison", "RAW_EQUAL");
            evidence.put("quoteText", (window == null ? "结构化全量统计：工作表【" : "仅限获授权行列的统计：工作表【") + counted.get("sheetName") + "】中，字段【"
                    + header + "】的原值严格等于【" + value + "】的记录共有 " + counted.get("count")
                    + " 行；统计范围为已解析的 " + counted.get("scannedRows") + " 行。");
            return Map.of("status", "COMPLETE", "evidence", evidence);
        } catch (IllegalArgumentException | IllegalStateException error) {
            return Map.of("status", "UNAVAILABLE", "reason", "表格数据不完整或无法确定字段，不能进行精确统计");
        }
    }

    /**
     * 使用后端白名单把唯一授权字段转换为查询计划。统计值由快照计算，绝不使用模型估算。
     *
     * @param match 表格与列的内部标识
     * @param header 用户明确指定且已匹配的表头
     * @param label 运算中文名称
     * @param window 受限明细和统计的行列规则，没有额外范围时为空
     * @return 完整的结构化证据或明确的无可用值说明
     */
    private Map<String, Object> aggregate(long[] match, String header, String label, RagWindow window) {
        String operation = OPERATIONS.get(label);
        var body = json.createObjectNode().put("columnId", match[1]).put("operation", operation);
        Map<String, Object> summary = window == null ? query.query(match[0], body) : query.restricted(window, body);
        if (summary.get("value") == null)
            return Map.of("status", "UNAVAILABLE", "reason", "统计字段没有可计算的值");
        String rounding = Boolean.TRUE.equals(summary.get("exact")) ? "" : "（四舍五入保留十二位小数）";
        Map<String, Object> evidence = new LinkedHashMap<String, Object>();
        evidence.put("title", summary.get("sheetName"));
        evidence.put("versionId", summary.get("versionId"));
        evidence.put("documentId", summary.get("documentId"));
        evidence.put("tableId", match[0]);
        evidence.put("columnId", match[1]);
        evidence.put("operation", operation);
        evidence.put("complete", true);
        evidence.put("quoteText", (window == null ? "结构化全量统计：工作表【" : "仅限获授权行列的统计：工作表【") + summary.get("sheetName") + "】的字段【"
                + header + "】" + label + "为 " + summary.get("value") + rounding
                + "，已扫描 " + summary.get("scannedRows") + " 行，空值或缺失 " + summary.get("emptyRows") + " 行。");
        return Map.of("status", "COMPLETE", "evidence", evidence);
    }

    /**
     * 对第三方传入的知识标签组进行与普通召回一致的文档过滤。
     *
     * @param knowledgeId 当前绑定的知识库标识
     * @param document 文档元数据
     * @return 没有标签限制或满足全部标签组时为 true
     */
    private boolean allowed(long knowledgeId, KnowledgeDocumentMeta document) {
        List<List<String>> groups = ModelCallContext.knowledgeTagGroups(knowledgeId);
        if (groups == null || groups.isEmpty()) return true;
        try {
            List<String> tags = document.tagsJson == null || document.tagsJson.isBlank()
                    ? List.of() : KnowledgeTagFilter.tags(json.readTree(document.tagsJson));
            return KnowledgeTagFilter.matches(tags, groups);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("文档标签格式异常，已停止表格查询", error);
        }
    }
}
