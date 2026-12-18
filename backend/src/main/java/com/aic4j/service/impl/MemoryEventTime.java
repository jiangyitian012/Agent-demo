package com.aic4j.service.impl;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 只解析无歧义的日期，周结束时间为开区间。 */
final class MemoryEventTime {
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

    private MemoryEventTime() {}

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
            return Optional.empty();
        }
    }

    static Optional<Range> queryWindow(String query, LocalDateTime anchor) {
        if (query == null) return Optional.empty();
        Matcher match = QUERY.matcher(query);
        return match.find() ? resolve(match.group(), anchor) : Optional.empty();
    }

    private static int weeks(String value) {
        if ("上上".equals(value)) return -2;
        if ("上".equals(value)) return -1;
        if ("下".equals(value)) return 1;
        if ("下下".equals(value)) return 2;
        return 0;
    }

    private static Range day(LocalDate date) {
        return new Range(date, date.plusDays(1), "DAY");
    }
}
