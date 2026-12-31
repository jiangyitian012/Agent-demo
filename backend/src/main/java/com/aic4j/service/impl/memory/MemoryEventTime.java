package com.aic4j.service.impl.memory;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 事件时间解析器：把明确日期和部分中文相对时间转换为日期范围。
 * 范围采用左闭右开表示，例如某天为 [当天, 次日)，某周为 [周一, 下周一)。
 */
final class MemoryEventTime {
    /**
     * 日期范围：start 为起始日，end 为不包含的结束日，precision 表示 DAY、WEEK 或 RANGE。
     */
    record Range(LocalDate start, LocalDate end, String precision) {}

    private static final Pattern WEEKDAY =
            Pattern.compile("^(上上|下下|上|下|本|这)(?:周|星期|礼拜)([一二三四五六日天])$");
    private static final Pattern WEEK = Pattern.compile("^(上上|下下|上|下|本|这)(?:周|星期|礼拜)$");
    private static final Pattern DATE = Pattern.compile("^(\\d{4})年(\\d{1,2})月(\\d{1,2})(?:日|号)?$");
    private static final Pattern MONTH_DAY = Pattern.compile("^(本月|这个月|下个月|上个月)(\\d{1,2})(?:日|号)$");
    private static final Pattern RANGE =
            Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})\\s*(?:至|到|~|～)\\s*(\\d{4}-\\d{2}-\\d{2})$");
    private static final Pattern QUERY =
            Pattern.compile(
                    "\\d{4}-\\d{2}-\\d{2}|\\d{4}年\\d{1,2}月\\d{1,2}(?:日|号)?|(?:上上|下下|上|下|本|这)(?:周|星期|礼拜)[一二三四五六日天]?|(?:本月|这个月|下个月|上个月)\\d{1,2}(?:日|号)|大后天|今天|明天|后天|昨天|前天");

    /**
     * 工具类只提供静态日期解析方法，不需要实例化。
     */
    private MemoryEventTime() {}

    /**
     * 解析完整的日期文本，例如“明天”“下周一”“本月15日”和 ISO 日期范围。
     * 周以周一为起点；输入日期范围的末日按包含处理，再转换为右开结束日。
     *
     * @param raw 待解析的完整日期表达式，可为空
     * @param anchor 相对日期的基准时间，可为空
     * @return 可确定日期时返回半开区间；表达式无效、有歧义或缺少基准时返回空值
     */
    static Optional<Range> resolve(String raw, LocalDateTime anchor) {
        if (raw == null || anchor == null) return Optional.empty();
        String text = raw.trim();
        LocalDate day = anchor.toLocalDate();
        if ("今天".equals(text)) return Optional.of(day(day));
        if ("明天".equals(text)) return Optional.of(day(day.plusDays(1)));
        if ("后天".equals(text)) return Optional.of(day(day.plusDays(2)));
        if ("大后天".equals(text)) return Optional.of(day(day.plusDays(3)));
        if ("昨天".equals(text)) return Optional.of(day(day.minusDays(1)));
        if ("前天".equals(text)) return Optional.of(day(day.minusDays(2)));
        // 相对星期先定位到基准日期所在周的周一，再按周偏移和星期序号计算具体日期。
        Matcher weekday = WEEKDAY.matcher(text);
        if (weekday.matches()) {
            int shift = weeks(weekday.group(1));
            int number = "天".equals(weekday.group(2)) ? 7 : "一二三四五六日".indexOf(weekday.group(2)) + 1;
            return Optional.of(
                    day(
                            day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                                    .plusWeeks(shift)
                                    .plusDays(number - 1)));
        }
        Matcher week = WEEK.matcher(text);
        if (week.matches()) {
            int shift = weeks(week.group(1));
            LocalDate start =
                    day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(shift);
            return Optional.of(new Range(start, start.plusWeeks(1), "WEEK"));
        }
        try {
            // 明确日期范围的结束日期在原表达中是包含的，内部加一天转成右开区间。
            Matcher range = RANGE.matcher(text);
            if (range.matches()) {
                LocalDate start = LocalDate.parse(range.group(1));
                LocalDate end = LocalDate.parse(range.group(2));
                if (end.isBefore(start)) return Optional.empty();
                return Optional.of(
                        new Range(start, end.plusDays(1), start.equals(end) ? "DAY" : "RANGE"));
            }
            Matcher relativeMonth = MONTH_DAY.matcher(text);
            if (relativeMonth.matches()) {
                String month = relativeMonth.group(1);
                int shift = "下个月".equals(month) ? 1 : "上个月".equals(month) ? -1 : 0;
                return Optional.of(
                        day(
                                day.withDayOfMonth(1)
                                        .plusMonths(shift)
                                        .withDayOfMonth(Integer.parseInt(relativeMonth.group(2)))));
            }
            Matcher date = DATE.matcher(text);
            LocalDate parsed =
                    date.matches()
                            ? LocalDate.of(
                                    Integer.parseInt(date.group(1)),
                                    Integer.parseInt(date.group(2)),
                                    Integer.parseInt(date.group(3)))
                            : LocalDate.parse(text);
            return Optional.of(day(parsed));
        } catch (DateTimeException | NumberFormatException invalid) {
            // 非法日期不猜测，例如不存在的月日返回空值。
            return Optional.empty();
        }
    }

    /**
     * 从用户问题中找到第一个支持的日期表达式，再按基准时间解析查询窗口。
     *
     * @param query 用户问题，可为空
     * @param anchor 解析相对日期所需的基准时间
     * @return 找到且解析成功时返回日期范围，否则返回空值
     */
    static Optional<Range> queryWindow(String query, LocalDateTime anchor) {
        if (query == null) return Optional.empty();
        Matcher match = QUERY.matcher(query);
        return match.find() ? resolve(match.group(), anchor) : Optional.empty();
    }

    /**
     * 将“上上、上、下、下下”转换为相对于本周的周数偏移。
     *
     * @param value 正则匹配到的相对周前缀
     * @return 对应 -2、-1、1、2；本周或其他值为 0
     */
    private static int weeks(String value) {
        if ("上上".equals(value)) return -2;
        if ("上".equals(value)) return -1;
        if ("下".equals(value)) return 1;
        if ("下下".equals(value)) return 2;
        return 0;
    }

    /**
     * 构造覆盖单个自然日的半开日期范围。
     *
     * @param date 需要表示的日期
     * @return 起始为 date、结束为次日、精度为 DAY 的范围
     */
    private static Range day(LocalDate date) {
        return new Range(date, date.plusDays(1), "DAY");
    }
}
