package com.petcare.o2o.module.admin;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class AnalyticsTimeWindow {

    static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter SHORT_DAY_FMT = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter FULL_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter MONTH_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    enum PeriodType {
        DAY, WEEK, MONTH, YEAR, CUSTOM
    }

    enum Granularity {
        HOUR, THREE_HOURS, DAY, WEEK, MONTH, QUARTER, YEAR
    }

    record TimeBucket(
        String periodKey,
        String label,
        String fullLabel,
        LocalDateTime start,
        LocalDateTime endInclusive,
        boolean isFuture
    ) {}

    record ResolvedWindow(
        PeriodType periodType,
        LocalDate anchorDate,
        LocalDate startDate,
        LocalDate endDate,
        Granularity granularity,
        LocalDateTime nowVn,
        boolean isOngoing,
        LocalDateTime currentComparisonEnd,
        LocalDateTime previousComparisonStart,
        LocalDateTime previousComparisonEnd,
        String comparisonLabel,
        List<TimeBucket> buckets
    ) {}

    private AnalyticsTimeWindow() {}

    static ResolvedWindow resolve(
        String rawPeriodType,
        String rawAnchorDate,
        String rawStartDate,
        String rawEndDate,
        String rawGroupBy,
        String legacyRange,
        String legacyMonth,
        LocalDateTime nowVnOverride
    ) {
        LocalDateTime nowVn = nowVnOverride != null ? nowVnOverride : LocalDateTime.now(VN_ZONE);
        LocalDate today = nowVn.toLocalDate();

        LocalDate anchor = parseDate(rawAnchorDate);
        LocalDate start = parseDate(rawStartDate);
        LocalDate end = parseDate(rawEndDate);
        PeriodType periodType = parsePeriodType(rawPeriodType);

        if (periodType == null && legacyMonth != null && !legacyMonth.isBlank()) {
            YearMonth ym = parseYearMonth(legacyMonth);
            if (ym != null) {
                periodType = PeriodType.MONTH;
                anchor = ym.atDay(1);
                start = ym.atDay(1);
                end = ym.atEndOfMonth();
            }
        }

        if (periodType == null && rawStartDate != null && rawEndDate != null && start != null && end != null) {
            periodType = PeriodType.CUSTOM;
        }

        if (periodType == null && legacyRange != null && !legacyRange.isBlank()) {
            if ("all".equalsIgnoreCase(legacyRange)) {
                periodType = PeriodType.CUSTOM;
                start = today.minusMonths(11).withDayOfMonth(1);
                end = today;
                anchor = today;
            } else if ("7d".equalsIgnoreCase(legacyRange)) {
                periodType = PeriodType.CUSTOM;
                start = today.minusDays(6);
                end = today;
                anchor = today;
            } else if ("30d".equalsIgnoreCase(legacyRange)) {
                periodType = PeriodType.CUSTOM;
                start = today.minusDays(29);
                end = today;
                anchor = today;
            } else if ("90d".equalsIgnoreCase(legacyRange)) {
                periodType = PeriodType.CUSTOM;
                start = today.minusDays(89);
                end = today;
                anchor = today;
            } else {
                periodType = PeriodType.CUSTOM;
                start = today.minusDays(179);
                end = today;
                anchor = today;
            }
        }

        if (periodType == null) {
            periodType = PeriodType.MONTH;
        }
        if (anchor == null) {
            anchor = start != null ? start : today;
        }

        switch (periodType) {
            case DAY -> {
                start = anchor;
                end = anchor;
            }
            case WEEK -> {
                start = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                end = anchor.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            }
            case MONTH -> {
                YearMonth ym = YearMonth.from(anchor);
                start = ym.atDay(1);
                end = ym.atEndOfMonth();
            }
            case YEAR -> {
                start = LocalDate.of(anchor.getYear(), 1, 1);
                end = LocalDate.of(anchor.getYear(), 12, 31);
            }
            case CUSTOM -> {
                if (start == null && end == null) {
                    start = YearMonth.from(today).atDay(1);
                    end = YearMonth.from(today).atEndOfMonth();
                } else if (start == null) {
                    start = end;
                } else if (end == null) {
                    end = start;
                }
                if (end.isBefore(start)) {
                    LocalDate tmp = start;
                    start = end;
                    end = tmp;
                }
                anchor = end;
            }
        }

        Granularity granularity = resolveGranularity(periodType, start, end, parseGranularity(rawGroupBy));
        boolean isOngoing = !start.isAfter(today) && !end.isBefore(today);

        ComparisonWindow cmp = resolveComparison(periodType, start, end, today, nowVn, isOngoing);
        List<TimeBucket> buckets = buildBuckets(periodType, start, end, granularity, nowVn);

        return new ResolvedWindow(
            periodType,
            anchor,
            start,
            end,
            granularity,
            nowVn,
            isOngoing,
            cmp.currentEnd,
            cmp.prevStart,
            cmp.prevEnd,
            cmp.label,
            buckets
        );
    }

    static Granularity resolveGranularity(
        PeriodType periodType,
        LocalDate start,
        LocalDate end,
        Granularity requested
    ) {
        long spanDays = ChronoUnit.DAYS.between(start, end) + 1;
        return switch (periodType) {
            case DAY -> (requested == Granularity.THREE_HOURS) ? Granularity.THREE_HOURS : Granularity.HOUR;
            case WEEK -> Granularity.DAY;
            case MONTH -> (requested == Granularity.WEEK) ? Granularity.WEEK : Granularity.DAY;
            case YEAR -> (requested == Granularity.QUARTER) ? Granularity.QUARTER : Granularity.MONTH;
            case CUSTOM -> {
                List<Granularity> allowed = allowedCustomGranularities(spanDays);
                if (requested != null && allowed.contains(requested)) {
                    yield requested;
                }
                yield defaultCustomGranularity(spanDays);
            }
        };
    }

    private static Granularity defaultCustomGranularity(long spanDays) {
        if (spanDays <= 1) return Granularity.HOUR;
        if (spanDays <= 31) return Granularity.DAY;
        if (spanDays <= 90) return Granularity.WEEK;
        if (spanDays <= 365) return Granularity.MONTH;
        return Granularity.QUARTER;
    }

    private static List<Granularity> allowedCustomGranularities(long spanDays) {
        if (spanDays <= 1) return List.of(Granularity.HOUR, Granularity.THREE_HOURS);
        if (spanDays <= 31) return List.of(Granularity.DAY, Granularity.WEEK);
        if (spanDays <= 90) return List.of(Granularity.WEEK, Granularity.DAY, Granularity.MONTH);
        if (spanDays <= 365) return List.of(Granularity.MONTH, Granularity.WEEK, Granularity.QUARTER);
        return List.of(Granularity.QUARTER, Granularity.MONTH, Granularity.YEAR);
    }

    private record ComparisonWindow(
        LocalDateTime currentEnd,
        LocalDateTime prevStart,
        LocalDateTime prevEnd,
        String label
    ) {}

    private static ComparisonWindow resolveComparison(
        PeriodType periodType,
        LocalDate start,
        LocalDate end,
        LocalDate today,
        LocalDateTime nowVn,
        boolean isOngoing
    ) {
        LocalDateTime currentEnd = isOngoing ? nowVn : end.atTime(LocalTime.MAX);
        LocalDate prevStart;
        LocalDate prevEnd;
        String baseLabel;

        switch (periodType) {
            case DAY -> {
                prevStart = start.minusDays(1);
                prevEnd = prevStart;
                baseLabel = "So với ngày trước";
            }
            case WEEK -> {
                prevStart = start.minusWeeks(1);
                prevEnd = end.minusWeeks(1);
                baseLabel = "So với tuần trước";
            }
            case MONTH -> {
                YearMonth prevYm = YearMonth.from(start).minusMonths(1);
                prevStart = prevYm.atDay(1);
                prevEnd = prevYm.atEndOfMonth();
                baseLabel = "So với tháng trước";
            }
            case YEAR -> {
                int prevYear = start.getYear() - 1;
                prevStart = LocalDate.of(prevYear, 1, 1);
                prevEnd = LocalDate.of(prevYear, 12, 31);
                baseLabel = "So với năm trước";
            }
            case CUSTOM -> {
                long spanDays = ChronoUnit.DAYS.between(start, end) + 1;
                prevEnd = start.minusDays(1);
                prevStart = prevEnd.minusDays(spanDays - 1);
                baseLabel = "So với " + spanDays + " ngày trước";
            }
            default -> throw new IllegalStateException("Unexpected periodType: " + periodType);
        }

        if (!isOngoing) {
            return new ComparisonWindow(currentEnd, prevStart.atStartOfDay(), prevEnd.atTime(LocalTime.MAX), baseLabel);
        }

        LocalDateTime prevEndSameTime;
        if (periodType == PeriodType.MONTH) {
            YearMonth prevYm = YearMonth.from(prevStart);
            int cappedDay = Math.min(today.getDayOfMonth(), prevYm.lengthOfMonth());
            prevEndSameTime = LocalDateTime.of(prevYm.atDay(cappedDay), nowVn.toLocalTime());
            if (today.getDayOfMonth() > prevYm.lengthOfMonth()) {
                prevEndSameTime = prevEnd.atTime(LocalTime.MAX);
            }
        } else if (periodType == PeriodType.YEAR) {
            YearMonth prevTargetMonth = YearMonth.of(prevStart.getYear(), today.getMonthValue());
            int cappedDay = Math.min(today.getDayOfMonth(), prevTargetMonth.lengthOfMonth());
            prevEndSameTime = LocalDateTime.of(prevTargetMonth.atDay(cappedDay), nowVn.toLocalTime());
        } else {
            Duration elapsed = Duration.between(start.atStartOfDay(), nowVn);
            LocalDateTime candidate = prevStart.atStartOfDay().plus(elapsed);
            LocalDateTime maxPrev = prevEnd.atTime(LocalTime.MAX);
            prevEndSameTime = candidate.isAfter(maxPrev) ? maxPrev : candidate;
        }

        return new ComparisonWindow(
            currentEnd,
            prevStart.atStartOfDay(),
            prevEndSameTime,
            baseLabel + " (cùng thời điểm)"
        );
    }

    private static List<TimeBucket> buildBuckets(
        PeriodType periodType,
        LocalDate start,
        LocalDate end,
        Granularity granularity,
        LocalDateTime nowVn
    ) {
        List<TimeBucket> buckets = new ArrayList<>();
        switch (granularity) {
            case HOUR -> {
                for (int h = 0; h < 24; h++) {
                    LocalDateTime bStart = LocalDateTime.of(start, LocalTime.of(h, 0, 0));
                    LocalDateTime bEnd = LocalDateTime.of(start, LocalTime.of(h, 59, 59, 999_999_999));
                    String key = String.format("%sT%02d", start.format(DATE_FMT), h);
                    String label = String.format("%02dh", h);
                    String fullLabel = String.format("%02d:00–%02d:59 · %s", h, h, start.format(FULL_DATE_FMT));
                    buckets.add(new TimeBucket(key, label, fullLabel, bStart, bEnd, bStart.isAfter(nowVn)));
                }
            }
            case THREE_HOURS -> {
                for (int h = 0; h < 24; h += 3) {
                    int endHour = h + 2;
                    LocalDateTime bStart = LocalDateTime.of(start, LocalTime.of(h, 0, 0));
                    LocalDateTime bEnd = LocalDateTime.of(start, LocalTime.of(endHour, 59, 59, 999_999_999));
                    String key = String.format("%sT%02d-%02d", start.format(DATE_FMT), h, h + 3);
                    String label = String.format("%02d–%02dh", h, h + 3);
                    String fullLabel = String.format("%02d:00–%02d:59 · %s", h, endHour, start.format(FULL_DATE_FMT));
                    buckets.add(new TimeBucket(key, label, fullLabel, bStart, bEnd, bStart.isAfter(nowVn)));
                }
            }
            case DAY -> {
                LocalDate cursor = start;
                while (!cursor.isAfter(end)) {
                    LocalDateTime bStart = cursor.atStartOfDay();
                    LocalDateTime bEnd = cursor.atTime(LocalTime.MAX);
                    String key = cursor.format(DATE_FMT);
                    String label = periodType == PeriodType.WEEK
                        ? shortWeekday(cursor.getDayOfWeek())
                        : cursor.format(SHORT_DAY_FMT);
                    String fullLabel = fullWeekday(cursor.getDayOfWeek()) + ", " + cursor.format(FULL_DATE_FMT);
                    buckets.add(new TimeBucket(key, label, fullLabel, bStart, bEnd, bStart.isAfter(nowVn)));
                    cursor = cursor.plusDays(1);
                }
            }
            case WEEK -> {
                WeekFields wf = WeekFields.ISO;
                LocalDate cursor = start;
                int weekIndex = 1;
                while (!cursor.isAfter(end)) {
                    LocalDate weekEndCandidate = cursor.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
                    LocalDate sliceEnd = weekEndCandidate.isAfter(end) ? end : weekEndCandidate;
                    LocalDateTime bStart = cursor.atStartOfDay();
                    LocalDateTime bEnd = sliceEnd.atTime(LocalTime.MAX);
                    int isoWeek = cursor.get(wf.weekOfWeekBasedYear());
                    int isoYear = cursor.get(wf.weekBasedYear());
                    String key = String.format("%d-W%02d-%d", isoYear, isoWeek, weekIndex);
                    String label = "Tuần " + weekIndex;
                    String fullLabel = String.format(
                        "Tuần %d (%s – %s)",
                        weekIndex,
                        cursor.format(FULL_DATE_FMT),
                        sliceEnd.format(FULL_DATE_FMT)
                    );
                    buckets.add(new TimeBucket(key, label, fullLabel, bStart, bEnd, bStart.isAfter(nowVn)));
                    cursor = sliceEnd.plusDays(1);
                    weekIndex += 1;
                }
            }
            case MONTH -> {
                YearMonth ymCursor = YearMonth.from(start);
                YearMonth ymEnd = YearMonth.from(end);
                boolean singleYear = start.getYear() == end.getYear();
                while (!ymCursor.isAfter(ymEnd)) {
                    LocalDate mStart = ymCursor.atDay(1);
                    LocalDate mEnd = ymCursor.atEndOfMonth();
                    LocalDate effStart = mStart.isBefore(start) ? start : mStart;
                    LocalDate effEnd = mEnd.isAfter(end) ? end : mEnd;
                    LocalDateTime bStart = effStart.atStartOfDay();
                    LocalDateTime bEnd = effEnd.atTime(LocalTime.MAX);
                    String key = ymCursor.format(MONTH_KEY_FMT);
                    String label = singleYear
                        ? "T" + ymCursor.getMonthValue()
                        : String.format("T%d/%02d", ymCursor.getMonthValue(), ymCursor.getYear() % 100);
                    String fullLabel = String.format("Tháng %02d/%d", ymCursor.getMonthValue(), ymCursor.getYear());
                    buckets.add(new TimeBucket(key, label, fullLabel, bStart, bEnd, bStart.isAfter(nowVn)));
                    ymCursor = ymCursor.plusMonths(1);
                }
            }
            case QUARTER -> {
                int qCursorYear = start.getYear();
                int qCursorQuarter = (start.getMonthValue() - 1) / 3 + 1;
                int qEndYear = end.getYear();
                int qEndQuarter = (end.getMonthValue() - 1) / 3 + 1;
                boolean singleYear = qCursorYear == qEndYear;
                while (qCursorYear < qEndYear || (qCursorYear == qEndYear && qCursorQuarter <= qEndQuarter)) {
                    int firstMonth = (qCursorQuarter - 1) * 3 + 1;
                    LocalDate qStart = LocalDate.of(qCursorYear, firstMonth, 1);
                    LocalDate qEnd = YearMonth.of(qCursorYear, firstMonth + 2).atEndOfMonth();
                    LocalDate effStart = qStart.isBefore(start) ? start : qStart;
                    LocalDate effEnd = qEnd.isAfter(end) ? end : qEnd;
                    LocalDateTime bStart = effStart.atStartOfDay();
                    LocalDateTime bEnd = effEnd.atTime(LocalTime.MAX);
                    String key = qCursorYear + "-Q" + qCursorQuarter;
                    String label = singleYear
                        ? "Q" + qCursorQuarter
                        : String.format("Q%d/%02d", qCursorQuarter, qCursorYear % 100);
                    String fullLabel = String.format("Quý %d/%d (%s – %s)",
                        qCursorQuarter, qCursorYear, effStart.format(SHORT_DAY_FMT), effEnd.format(SHORT_DAY_FMT));
                    buckets.add(new TimeBucket(key, label, fullLabel, bStart, bEnd, bStart.isAfter(nowVn)));
                    qCursorQuarter += 1;
                    if (qCursorQuarter > 4) {
                        qCursorQuarter = 1;
                        qCursorYear += 1;
                    }
                }
            }
            case YEAR -> {
                for (int y = start.getYear(); y <= end.getYear(); y++) {
                    LocalDate yStart = LocalDate.of(y, 1, 1);
                    LocalDate yEnd = LocalDate.of(y, 12, 31);
                    LocalDate effStart = yStart.isBefore(start) ? start : yStart;
                    LocalDate effEnd = yEnd.isAfter(end) ? end : yEnd;
                    LocalDateTime bStart = effStart.atStartOfDay();
                    LocalDateTime bEnd = effEnd.atTime(LocalTime.MAX);
                    String key = String.valueOf(y);
                    buckets.add(new TimeBucket(key, key, "Năm " + y, bStart, bEnd, bStart.isAfter(nowVn)));
                }
            }
        }
        return buckets;
    }

    private static String shortWeekday(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "T2";
            case TUESDAY -> "T3";
            case WEDNESDAY -> "T4";
            case THURSDAY -> "T5";
            case FRIDAY -> "T6";
            case SATURDAY -> "T7";
            case SUNDAY -> "CN";
        };
    }

    private static String fullWeekday(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "Thứ Hai";
            case TUESDAY -> "Thứ Ba";
            case WEDNESDAY -> "Thứ Tư";
            case THURSDAY -> "Thứ Năm";
            case FRIDAY -> "Thứ Sáu";
            case SATURDAY -> "Thứ Bảy";
            case SUNDAY -> "Chủ Nhật";
        };
    }

    private static PeriodType parsePeriodType(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return PeriodType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Granularity parseGranularity(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Granularity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static YearMonth parseYearMonth(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return YearMonth.parse(raw.trim(), MONTH_KEY_FMT);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
