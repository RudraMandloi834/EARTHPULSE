package com.earthpulse.api.cricket.model;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Server-side discovery filters and pagination parameters applied cleanly at the
 * PostgreSQL query layer. Filtering never triggers extra provider requests.
 *
 * <p>{@code format} remains the single primary format for backward compatibility.
 * {@code formats} adds the multi-format family contract (e.g. the frontend's
 * "T20" selection expands to T20/T20I/Domestic T20/The Hundred/T10) so one
 * server request, one ranking and one page remain authoritative. When
 * {@code formats} is set it takes precedence over {@code format}.</p>
 */
public record CricketMatchFilter(
        CricketMatchFormat format,
        LocalDate from,
        LocalDate to,
        String series,
        String query,
        String team,
        String category,
        Boolean indiaOnly,
        String indiaCategory,
        String scope,
        String timezone,
        Integer page,
        Boolean excludeOverdue,
        Boolean overdueOnly,
        List<CricketMatchFormat> formats) {

    public static final ZoneId DEFAULT_TIMEZONE = ZoneId.of("Asia/Kolkata");
    public static final Duration OVERDUE_GRACE = Duration.ofHours(2);

    public static final CricketMatchFilter EMPTY =
            new CricketMatchFilter(null, null, null, null, null, null, null, null, null, null, null, 0, null, null, null);

    public CricketMatchFilter {
        page = page == null || page < 0 ? 0 : Math.min(page, 1000);
        formats = normalizeFormats(formats);
    }

    /** Backward-compatible 5-argument constructor. */
    public CricketMatchFilter(CricketMatchFormat format, LocalDate from, LocalDate to,
                              String series, String query) {
        this(format, from, to, series, query, null, null, null, null, null, null, 0, null, null, null);
    }

    /** Backward-compatible 11-argument constructor preserving Phase 4 tests. */
    public CricketMatchFilter(CricketMatchFormat format, LocalDate from, LocalDate to,
                              String series, String query, String team, String category,
                              Boolean indiaOnly, String scope, String timezone, Integer page) {
        this(format, from, to, series, query, team, category, indiaOnly, null, scope, timezone, page, null, null, null);
    }

    /** Backward-compatible 12-argument constructor preserving Phase 5–6 tests. */
    public CricketMatchFilter(CricketMatchFormat format, LocalDate from, LocalDate to,
                              String series, String query, String team, String category,
                              Boolean indiaOnly, String indiaCategory, String scope,
                              String timezone, Integer page) {
        this(format, from, to, series, query, team, category, indiaOnly, indiaCategory, scope, timezone, page, null, null, null);
    }

    /** Backward-compatible 14-argument constructor preserving the single-format contract. */
    public CricketMatchFilter(CricketMatchFormat format, LocalDate from, LocalDate to,
                              String series, String query, String team, String category,
                              Boolean indiaOnly, String indiaCategory, String scope,
                              String timezone, Integer page, Boolean excludeOverdue, Boolean overdueOnly) {
        this(format, from, to, series, query, team, category, indiaOnly, indiaCategory, scope,
                timezone, page, excludeOverdue, overdueOnly, null);
    }

    private static List<CricketMatchFormat> normalizeFormats(List<CricketMatchFormat> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<CricketMatchFormat> distinct = new LinkedHashSet<>();
        for (CricketMatchFormat value : raw) {
            if (value != null) {
                distinct.add(value);
            }
        }
        return List.copyOf(distinct);
    }

    /** Resolves the effective format set: multi-format list if present, else the primary format. */
    public List<CricketMatchFormat> effectiveFormats() {
        if (!formats.isEmpty()) {
            return formats;
        }
        return format == null ? List.of() : List.of(format);
    }

    public int safePage() {
        return page == null || page < 0 ? 0 : Math.min(page, 1000);
    }

    public ZoneId resolvedZoneId() {
        if (timezone == null || timezone.isBlank()) {
            return DEFAULT_TIMEZONE;
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (DateTimeException e) {
            return DEFAULT_TIMEZONE;
        }
    }

    public boolean matches(CricketMatch match) {
        if (match == null) {
            return false;
        }
        List<CricketMatchFormat> effectiveFormats = effectiveFormats();
        if (!effectiveFormats.isEmpty() && !effectiveFormats.contains(match.format())) {
            return false;
        }
        if (from != null || to != null) {
            if (match.scheduledAt() == null) {
                return false;
            }
            LocalDate date = match.scheduledAt().atZoneSameInstant(resolvedZoneId()).toLocalDate();
            if (from != null && date.isBefore(from)) {
                return false;
            }
            if (to != null && date.isAfter(to)) {
                return false;
            }
        }
        if (hasText(series) && !containsIgnoreCase(match.series(), series)) {
            return false;
        }
        if (hasText(team) && !matchesTeam(match, team)) {
            return false;
        }
        if (Boolean.TRUE.equals(indiaOnly) && !Boolean.TRUE.equals(match.indiaMatch())) {
            return false;
        }
        if (Boolean.FALSE.equals(indiaOnly) && Boolean.TRUE.equals(match.indiaMatch())) {
            return false;
        }
        if (hasText(indiaCategory)) {
            if (!Boolean.TRUE.equals(match.indiaMatch()) || !matchesIndiaCategorySelection(match.indiaCategory(), indiaCategory)) {
                return false;
            }
        }
        if (hasText(category) && !matchesCategorySelection(match, category)) {
            return false;
        }
        if (hasText(scope) && !equalsIgnoreCase(match.scope(), scope)) {
            return false;
        }
        if (hasText(query) && !matchesQuery(match, query)) {
            return false;
        }
        boolean overdue = CricketMatchStatus.SCHEDULED == match.status() && Boolean.TRUE.equals(match.overdue());
        if (Boolean.TRUE.equals(excludeOverdue) && overdue) {
            return false;
        }
        if (Boolean.TRUE.equals(overdueOnly) && !overdue) {
            return false;
        }
        return true;
    }

    private boolean matchesTeam(CricketMatch match, String term) {
        return match.teams() != null && match.teams().stream().anyMatch(entry ->
                containsIgnoreCase(entry.name(), term) || containsIgnoreCase(entry.shortName(), term));
    }

    private boolean matchesQuery(CricketMatch match, String term) {
        return CricketSearchSpec.parse(term).matches(match);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean containsIgnoreCase(String haystack, String needle) {
        if (haystack == null || needle == null) {
            return false;
        }
        return haystack.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private static boolean matchesIndiaCategorySelection(String matchIndiaCategory, String wanted) {
        String upperWanted = wanted.trim().toUpperCase(Locale.ROOT);
        String upperActual = matchIndiaCategory == null ? "" : matchIndiaCategory.trim().toUpperCase(Locale.ROOT);
        if ("NATIONAL_TEAMS".equals(upperWanted)) {
            return "MENS_INTERNATIONAL".equals(upperActual)
                    || "WOMENS_INTERNATIONAL".equals(upperActual)
                    || "YOUTH_U19".equals(upperActual)
                    || "INDIA_A".equals(upperActual);
        }
        if ("U19_INDIA_A".equals(upperWanted)) {
            return "YOUTH_U19".equals(upperActual) || "INDIA_A".equals(upperActual);
        }
        return upperActual.equals(upperWanted);
    }

    private static boolean matchesCategorySelection(CricketMatch match, String wanted) {
        String upperWanted = wanted.trim().toUpperCase(Locale.ROOT);
        String upperCat = match.category() == null ? "" : match.category().trim().toUpperCase(Locale.ROOT);
        String upperIndiaCat = match.indiaCategory() == null ? "" : match.indiaCategory().trim().toUpperCase(Locale.ROOT);
        if ("U19_INDIA_A".equals(upperWanted)) {
            return "YOUTH".equals(upperCat) || "YOUTH_U19".equals(upperIndiaCat) || "INDIA_A".equals(upperIndiaCat);
        }
        if ("NATIONAL_TEAMS".equals(upperWanted)) {
            return "INTERNATIONAL".equalsIgnoreCase(match.scope())
                    && !"DOMESTIC_INDIA".equals(upperIndiaCat)
                    && !"FRANCHISE_INDIA".equals(upperIndiaCat);
        }
        return upperCat.equals(upperWanted) || upperIndiaCat.equals(upperWanted);
    }

    private static boolean equalsIgnoreCase(String left, String right) {
        return left != null && right != null && left.trim().equalsIgnoreCase(right.trim());
    }
}
