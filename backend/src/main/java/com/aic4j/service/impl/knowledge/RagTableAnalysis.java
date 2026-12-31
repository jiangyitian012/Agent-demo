package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.RagTableCell;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 对一次已授权的表格查询按行执行白名单筛选与统计。只保留当前页行号、分组累计值及去重集合。
 * <p>每行的所有条件都进行类型检查，即使第一项不匹配也不能掩盖后续字段错误。
 * 任何越界、类型冲突或超时都会使整个请求失败，禁止把不完整的结果作为全表统计返回。
 */
final class RagTableAnalysis {
    private static final Set<String> OPERATIONS = Set.of("ROWS", "COUNT_ROWS", "COUNT_VALUES",
            "COUNT_DISTINCT", "SUM", "MIN", "MAX", "AVG");
    private static final Set<String> COMPARISONS = Set.of("EQ", "IN", "NUMBER_RANGE", "DATE_RANGE");
    private final List<Filter> filters = new ArrayList<Filter>();
    private final Set<Long> fields = new LinkedHashSet<Long>();
    private final Map<Group, Summary> groups = new LinkedHashMap<Group, Summary>();
    private final Summary total = new Summary();
    private final List<Integer> positions = new ArrayList<Integer>();
    private final String operation;
    private final long target;
    private final long group;
    private final boolean descending;
    private final int page;
    private final int size;
    private long distinctChars;
    private int observed;

    /**
     * 仅接受已定义的统计单位、条件组合和原始行号排序。校验之后由服务重新验证所有字段归属。
     *
     * @param body 结构化请求，原值和区间边界均为文本
     */
    RagTableAnalysis(JsonNode body) {
        checkKeys(body, Set.of("operation", "columnId", "groupBy", "filters", "order", "page", "pageSize"));
        operation = body.path("operation").asText();
        if (!OPERATIONS.contains(operation)) throw new IllegalArgumentException("统计操作无效");
        target = id(body.get("columnId"));
        fields.add(target);
        group = body.has("groupBy") ? id(body.get("groupBy")) : 0;
        if (group > 0) {
            if ("ROWS".equals(operation)) throw new IllegalArgumentException("明细分页不支持分组");
            fields.add(group);
        }
        String order = body.has("order") ? body.path("order").asText() : "ASC";
        if (!List.of("ASC", "DESC").contains(order)) throw new IllegalArgumentException("原始行号排序无效");
        descending = "DESC".equals(order);
        page = positive(body, "page", 1, 100000);
        size = positive(body, "pageSize", 10, 50);
        if (!body.has("filters")) return;
        if (!body.path("filters").isArray() || body.path("filters").size() > 8)
            throw new IllegalArgumentException("最多设置八项筛选条件");
        for (JsonNode item : body.path("filters")) {
            Filter filter = parse(item);
            filters.add(filter);
            fields.add(filter.field);
        }
    }

    /** 拒绝未知请求参数，防止把未执行的过滤条件误当成已生效。 */
    private void checkKeys(JsonNode item, Set<String> allowed) {
        if (item == null || !item.isObject()) throw new IllegalArgumentException("请求对象无效");
        var names = item.fieldNames();
        while (names.hasNext()) if (!allowed.contains(names.next())) throw new IllegalArgumentException("含未支持的查询参数");
    }

    /** 拒绝小数、字符串和溢出编号，不允许枚举未授权的表格字段。 */
    private long id(JsonNode item) {
        if (item == null || !item.isIntegralNumber() || !item.canConvertToLong() || item.longValue() < 1)
            throw new IllegalArgumentException("请选择有效字段");
        return item.longValue();
    }

    /** 页码按一开始计算，超限时明确拒绝。 */
    private int positive(JsonNode body, String name, int fallback, int limit) {
        if (!body.has(name)) return fallback;
        long value = id(body.get(name));
        if (value > limit) throw new IllegalArgumentException("分页参数超过上限");
        return (int) value;
    }

    /** 原始文本不裁剪空格，保证编号及包含空格的原值可精确匹配。 */
    private String text(JsonNode item) {
        if (item == null || !item.isTextual() || item.textValue().length() > 32767)
            throw new IllegalArgumentException("查询值必须为长度不超过 32767 的文本");
        return item.textValue();
    }

    /** 只比较有限精度的十进制数，防止指数或小数位数过大导致资源耗尽。 */
    private BigDecimal decimal(String value) {
        try {
            if (value != null && value.length() <= 128) {
                BigDecimal number = new BigDecimal(value);
                if (number.precision() <= 30 && Math.abs((long) number.scale()) <= 30) return number;
            }
        } catch (NumberFormatException ignored) {
            // 统一返回脱敏错误，不把可能含有敏感内容的单元格返回客户端。
        }
        throw new IllegalArgumentException("数值无效或精度超过允许范围");
    }

    /** Excel 时间为本地日期时间，不引入时区换算，区间包含起止两端。 */
    private LocalDateTime date(JsonNode item) {
        try {
            return LocalDateTime.parse(text(item).replace(' ', 'T'));
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("日期时间请使用 yyyy-MM-dd HH:mm:ss");
        }
    }

    /** 解析一种明确的筛选语义，范围和集合均拒绝空条件。 */
    private Filter parse(JsonNode item) {
        String op = item.path("op").asText();
        long field = id(item.get("columnId"));
        if (!COMPARISONS.contains(op)) throw new IllegalArgumentException("不支持的比较方式");
        Set<String> values = new HashSet<String>();
        if ("EQ".equals(op)) {
            checkKeys(item, Set.of("columnId", "op", "value"));
            values.add(text(item.get("value")));
        } else if ("IN".equals(op)) {
            checkKeys(item, Set.of("columnId", "op", "values"));
            JsonNode candidates = item.path("values");
            if (!candidates.isArray() || candidates.isEmpty() || candidates.size() > 50)
                throw new IllegalArgumentException("集合需要 1 至 50 个值");
            for (JsonNode value : candidates) values.add(text(value));
        } else {
            checkKeys(item, Set.of("columnId", "op", "min", "max"));
            if (!item.has("min") && !item.has("max")) throw new IllegalArgumentException("请设置至少一个区间端点");
            if ("NUMBER_RANGE".equals(op)) {
                BigDecimal low = item.has("min") ? decimal(text(item.get("min"))) : null;
                BigDecimal high = item.has("max") ? decimal(text(item.get("max"))) : null;
                if (low != null && high != null && low.compareTo(high) > 0) throw new IllegalArgumentException("数值区间颠倒");
                return new Filter(field, values, low, high, null, null);
            }
            LocalDateTime from = item.has("min") ? date(item.get("min")) : null;
            LocalDateTime to = item.has("max") ? date(item.get("max")) : null;
            if (from != null && to != null && from.isAfter(to)) throw new IllegalArgumentException("时间区间颠倒");
            return new Filter(field, values, null, null, from, to);
        }
        return new Filter(field, values, null, null, null, null);
    }

    /** 结构化筛选条件。集合非空表示原文比较，其余按显式端点类型比较。 */
    private record Filter(long field, Set<String> values, BigDecimal low, BigDecimal high,
                          LocalDateTime from, LocalDateTime to) {}

    /** 区分缺失、空值、空文本、数字及同形文本，防止分组时误合并。 */
    private record Group(String type, String value) {}

    /** 空单元格和缺失位置不参与数值运算，显式空字符串保留为文本。 */
    private boolean blank(RagTableCell cell) {
        return "MISSING".equals(cell.valueType) || "EMPTY".equals(cell.valueType);
    }

    /** 确认原始类型后再进行十进制转换，禁止将手机号等文本擅自转为数字。 */
    private BigDecimal numeric(RagTableCell cell) {
        if (!"NUMBER".equals(cell.valueType)) throw new IllegalArgumentException("包含非数值单元格，无法执行数值运算");
        return decimal(cell.numberValue);
    }

    /** 验证本行是否满足一个条件。用户指定日期或数字区间时拒绝混合类型。 */
    private boolean matches(Filter filter, RagTableCell cell) {
        if (blank(cell)) return false;
        if (!filter.values.isEmpty()) return filter.values.contains(cell.rawValue);
        if (filter.low != null || filter.high != null) {
            BigDecimal value = numeric(cell);
            return (filter.low == null || value.compareTo(filter.low) >= 0)
                    && (filter.high == null || value.compareTo(filter.high) <= 0);
        }
        if (!"DATETIME".equals(cell.valueType) || cell.dateValue == null)
            throw new IllegalArgumentException("时间列存在非日期内容");
        return (filter.from == null || !cell.dateValue.isBefore(filter.from))
                && (filter.to == null || !cell.dateValue.isAfter(filter.to));
    }

    /** 扫描器只申请目标字段、条件字段和分组字段，不允许绕过字段校验。 */
    Set<Long> fields() { return Set.copyOf(fields); }
    /** 是否按源行号倒序分页。 */
    boolean descending() { return descending; }
    /** 明细结果只需二次读取这一页的原始单元格。 */
    List<Integer> positions() { return List.copyOf(positions); }

    /**
     * 累计一条已完整读取的物理行。过滤先于聚合，分页只影响输出明细。
     *
     * @param sourceRow 原文中的行号
     * @param row 参与计算的各字段
     */
    void accept(int sourceRow, Map<Long, RagTableCell> row) {
        if (!row.keySet().equals(fields)) throw new IllegalStateException("行列关系不完整，无法统计");
        for (RagTableCell cell : row.values()) {
            if (!Boolean.TRUE.equals(cell.reliable)) throw new IllegalStateException("查询列存在不可靠的单元格");
        }
        observed++;
        boolean selected = true;
        for (Filter filter : filters) selected &= matches(filter, row.get(filter.field));
        if (!selected) return;
        RagTableCell value = row.get(target);
        total.add(value);
        if ("ROWS".equals(operation) && total.count > (page - 1) * size && positions.size() < size)
            positions.add(sourceRow);
        if (group == 0) return;
        RagTableCell key = row.get(group);
        Group label = new Group(key.valueType, key.rawValue);
        if (key.rawValue.length() > 1024) throw new IllegalArgumentException("分组值过长，请缩小范围");
        if (!groups.containsKey(label)) {
            if (groups.size() >= 500) throw new IllegalArgumentException("超过 500 组，请缩小范围");
            groups.put(label, new Summary());
        }
        groups.get(label).add(value);
    }

    /** 完整性核对通过后才返回统计结果与分组，未匹配时不把空集合的平均值伪造为零。 */
    Map<String, Object> finish(long expected) {
        if (observed != expected) throw new IllegalStateException("实际扫描行数与快照不符");
        Map<String, Object> result = total.view();
        result.put("scannedRows", observed);
        result.put("operation", operation);
        result.put("columnId", target);
        result.put("page", page);
        result.put("pageSize", size);
        result.put("complete", true);
        List<Map<String, Object>> statistics = new ArrayList<Map<String, Object>>();
        for (Map.Entry<Group, Summary> entry : groups.entrySet()) {
            Map<String, Object> item = entry.getValue().view();
            item.put("group", entry.getKey().value);
            item.put("groupType", entry.getKey().type);
            statistics.add(item);
        }
        result.put("groups", statistics);
        return result;
    }

    /** 全表和每组使用相同的累计逻辑，区分行数、非空值、去重数和十进制运算。 */
    private final class Summary {
        private final Set<Group> unique = new HashSet<Group>();
        private int count;
        private int valid;
        private BigDecimal sum = BigDecimal.ZERO;
        private BigDecimal min;
        private BigDecimal max;

        /** 计数单位来自请求白名单，不把原值中多个事件拆开计数。 */
        void add(RagTableCell cell) {
            count++;
            if (blank(cell)) return;
            valid++;
            if ("COUNT_DISTINCT".equals(operation)) {
                if (unique.add(new Group(cell.valueType, cell.rawValue))) distinctChars += cell.rawValue.length();
                if (distinctChars > 4_000_000) throw new IllegalArgumentException("去重值过多，请缩小范围");
            } else if (List.of("SUM", "MIN", "MAX", "AVG").contains(operation)) {
                BigDecimal value = numeric(cell);
                sum = sum.add(value);
                if (min == null || value.compareTo(min) < 0) min = value;
                if (max == null || value.compareTo(max) > 0) max = value;
            }
        }

        /** 不能整除的平均值四舍五入到小数点后十二位，并显式标注。 */
        Map<String, Object> view() {
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            BigDecimal value = null;
            boolean exact = true;
            if ("COUNT_DISTINCT".equals(operation)) value = BigDecimal.valueOf(unique.size());
            else if ("COUNT_VALUES".equals(operation)) value = BigDecimal.valueOf(valid);
            else if ("COUNT_ROWS".equals(operation) || "ROWS".equals(operation)) value = BigDecimal.valueOf(count);
            else if (valid > 0) {
                if ("MIN".equals(operation)) value = min;
                else if ("MAX".equals(operation)) value = max;
                else if ("SUM".equals(operation)) value = sum;
                else {
                    try {
                        value = sum.divide(BigDecimal.valueOf(valid));
                    } catch (ArithmeticException repeating) {
                        exact = false;
                        value = sum.divide(BigDecimal.valueOf(valid), 12, RoundingMode.HALF_UP);
                    }
                }
            }
            result.put("value", value == null ? null : value.toPlainString());
            result.put("exact", exact);
            result.put("rounding", exact ? "NONE" : "HALF_UP_12_DECIMALS");
            result.put("count", count);
            result.put("valueCount", valid);
            result.put("emptyRows", count - valid);
            return result;
        }
    }
}
