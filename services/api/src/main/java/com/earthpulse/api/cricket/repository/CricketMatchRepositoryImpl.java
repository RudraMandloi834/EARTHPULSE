package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketStatusAuthority;
import com.earthpulse.api.cricket.model.CricketSearchSpec;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Server-side filtered, indexed, and stably paginated PostgreSQL queries for
 * {@link CricketMatchRepository}. Uses lightweight DTO projections that project
 * only compact innings headers (teamName, overs, runs, wickets) on list reads.
 */
public class CricketMatchRepositoryImpl implements CricketMatchRepositoryCustom {

    private static final String BASE_SELECT = """
            SELECT
                m.id,
                m.provider,
                m.primary_provider,
                m.status,
                m.match_phase,
                m.format,
                m.series,
                m.venue,
                m.headline,
                m.teams::text AS teams_json,
                m.score::text AS score_json,
                CASE
                    WHEN m.innings IS NOT NULL
                         AND jsonb_typeof(m.innings) = 'array'
                         AND jsonb_array_length(m.innings) > 0
                    THEN (
                        SELECT jsonb_agg(jsonb_build_object(
                            'teamName', elem->'teamName',
                            'overs', elem->'overs',
                            'runs', elem->'runs',
                            'wickets', elem->'wickets'
                        ))::text
                        FROM jsonb_array_elements(m.innings) AS elem
                    )
                    ELSE NULL
                END AS compact_innings_json,
                COALESCE(m.scorecard_available, FALSE) AS scorecard_available,
                m.scheduled_at,
                m.home_team_id,
                m.away_team_id,
                m.series_id,
                m.category,
                m.scope,
                m.is_india_match,
                m.india_category,
                m.updated_at,
                m.status_observed_at,
                m.status_provider,
                m.actual_start_at,
                m.venue_timezone,
                COUNT(*) OVER() AS total_count
            FROM cricket_matches m
            """;

    private static final String RELEVANCE_TIER_SQL = """
            CASE
                WHEN m.is_india_match = TRUE AND UPPER(COALESCE(m.india_category, '')) = 'MENS_INTERNATIONAL' THEN 10
                WHEN UPPER(COALESCE(m.scope, '')) = 'INTERNATIONAL'
                     AND UPPER(COALESCE(m.category, '')) = 'MENS'
                     AND UPPER(COALESCE(m.india_category, '')) NOT IN ('YOUTH_U19', 'INDIA_A', 'DOMESTIC_INDIA', 'FRANCHISE_INDIA') THEN 15
                WHEN m.is_india_match = TRUE AND UPPER(COALESCE(m.india_category, '')) = 'WOMENS_INTERNATIONAL' THEN 20
                WHEN UPPER(COALESCE(m.scope, '')) = 'INTERNATIONAL'
                     AND (UPPER(COALESCE(m.category, '')) = 'WOMENS'
                          OR (UPPER(COALESCE(m.category, '')) = 'UNKNOWN'
                              AND m.headline ~* '\\y(women|womens|woman|wmns)\\y'))
                     AND UPPER(COALESCE(m.india_category, '')) NOT IN ('YOUTH_U19', 'INDIA_A', 'DOMESTIC_INDIA', 'FRANCHISE_INDIA') THEN 25
                WHEN UPPER(COALESCE(m.scope, '')) = 'INTERNATIONAL'
                     AND UPPER(COALESCE(m.category, '')) <> 'YOUTH'
                     AND UPPER(COALESCE(m.india_category, '')) NOT IN ('YOUTH_U19', 'INDIA_A', 'DOMESTIC_INDIA', 'FRANCHISE_INDIA') THEN 30
                WHEN UPPER(COALESCE(m.india_category, '')) IN ('INDIA_A', 'YOUTH_U19') THEN 40
                WHEN UPPER(COALESCE(m.category, '')) = 'YOUTH' THEN 42
                WHEN UPPER(COALESCE(m.india_category, '')) = 'FRANCHISE_INDIA' THEN 50
                WHEN UPPER(COALESCE(m.scope, '')) = 'FRANCHISE' THEN 52
                WHEN UPPER(COALESCE(m.india_category, '')) = 'DOMESTIC_INDIA' THEN 60
                WHEN UPPER(COALESCE(m.scope, '')) = 'DOMESTIC' THEN 62
                ELSE 70
            END""";

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public CricketMatchRepositoryImpl(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<CricketMatchPageResult> queryMatches(CricketMatchStatus status,
                                                       CricketMatchFilter filter,
                                                       int limit) {
        return queryMatchesForStatuses(status == null ? null : List.of(status), filter, limit);
    }

    @Override
    public Optional<CricketMatchPageResult> queryMatchesForStatuses(List<CricketMatchStatus> statuses,
                                                       CricketMatchFilter filter,
                                                       int limit) {
        CricketMatchFilter safeFilter = filter == null ? CricketMatchFilter.EMPTY : filter;
        int safeLimit = Math.max(1, Math.min(limit, 50));
        int safePage = safeFilter.safePage();
        long offset = (long) safePage * safeLimit;

        StringBuilder where = new StringBuilder("""
                 WHERE NOT EXISTS (
                    SELECT 1 FROM cricket_provider_mappings pm
                    WHERE pm.provider = m.provider
                      AND pm.provider_id = m.provider_id
                      AND pm.internal_id <> m.id
                )""");
        MapSqlParameterSource params = new MapSqlParameterSource();

        appendStatusPredicates(statuses, where, params);
        appendFilterPredicates(safeFilter, where, params);

        params.addValue("limit", safeLimit);
        params.addValue("offset", offset);

        String timeDirection = isAllTerminal(statuses) ? "DESC" : "ASC";
        String sql = BASE_SELECT
                + where
                + " ORDER BY " + RELEVANCE_TIER_SQL + " ASC, m.scheduled_at " + timeDirection + " NULLS LAST, m.id ASC"
                + " LIMIT :limit OFFSET :offset";

        List<RowWithTotal> fetched = jdbcTemplate.query(sql, params, (rs, rowNum) -> new RowWithTotal(
                new CricketMatchSummaryProjection(
                        rs.getString("id"),
                        rs.getString("provider"),
                        rs.getString("primary_provider"),
                        rs.getString("status"),
                        rs.getString("match_phase"),
                        rs.getString("format"),
                        rs.getString("series"),
                        rs.getString("venue"),
                        rs.getString("headline"),
                        rs.getString("teams_json"),
                        rs.getString("score_json"),
                        rs.getString("compact_innings_json"),
                        rs.getBoolean("scorecard_available"),
                        toOffsetDateTime(rs.getTimestamp("scheduled_at")),
                        rs.getString("home_team_id"),
                        rs.getString("away_team_id"),
                        rs.getString("series_id"),
                        rs.getString("category"),
                        rs.getString("scope"),
                        rs.getBoolean("is_india_match"),
                        rs.getString("india_category"),
                        toInstant(rs.getTimestamp("updated_at")),
                        toInstant(rs.getTimestamp("status_observed_at")),
                        rs.getString("status_provider"),
                        toOffsetDateTime(rs.getTimestamp("actual_start_at")),
                        rs.getString("venue_timezone")),
                rs.getLong("total_count")));

        long totalItems;
        if (!fetched.isEmpty()) {
            totalItems = fetched.get(0).totalCount();
        } else if (offset > 0) {
            Long counted = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cricket_matches m" + where,
                    params, Long.class);
            totalItems = counted == null ? 0L : counted;
        } else {
            totalItems = 0L;
        }

        List<CricketMatchSummaryProjection> rows = fetched.stream()
                .map(RowWithTotal::projection)
                .toList();
        return Optional.of(new CricketMatchPageResult(rows, totalItems, safePage, safeLimit));
    }

    @Override
    public Optional<List<CricketCompetitionSummaryProjection>> aggregateCompetitions(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = """
                SELECT
                    COALESCE(
                        MAX(cs.id),
                        'comp:' || substr(md5(lower(btrim(m.series))), 1, 16)
                    ) AS id,
                    m.series AS name,
                    COALESCE(MAX(cs.format), MIN(m.format)) AS format,
                    MAX(cs.season) AS season,
                    COUNT(*)::int AS match_count,
                    COUNT(*) FILTER (
                        WHERE m.status IN ('LIVE', 'INNINGS_BREAK', 'DELAYED', 'INTERRUPTED', 'STUMPS')
                          AND COALESCE(m.match_phase, '') <> 'COMPLETED'
                          AND m.status_observed_at IS NOT NULL
                          AND m.status_provider IS NOT NULL
                          AND """ + activeStatusFreshnessPredicate() + """
                    )::int AS live_count,
                    COUNT(*) FILTER (WHERE m.status = 'SCHEDULED')::int AS upcoming_count,
                    COUNT(*) FILTER (
                        WHERE m.status IN ('COMPLETED', 'ABANDONED', 'CANCELLED', 'POSTPONED', 'NO_RESULT')
                           OR (m.status = 'LIVE' AND m.match_phase = 'COMPLETED')
                    )::int AS completed_count
                FROM cricket_matches m
                LEFT JOIN LATERAL (
                    SELECT s.id, s.format, s.season
                    FROM cricket_series s
                    WHERE s.id = m.series_id
                      AND LOWER(btrim(s.name)) = LOWER(btrim(m.series))
                    UNION ALL
                    SELECT s.id, s.format, s.season
                    FROM cricket_series s
                    WHERE LOWER(btrim(s.name)) = LOWER(btrim(m.series))
                    LIMIT 1
                ) cs ON TRUE
                WHERE m.series IS NOT NULL AND btrim(m.series) <> ''
                  AND NOT EXISTS (
                      SELECT 1
                      FROM cricket_provider_mappings pm
                      WHERE pm.provider = m.provider
                        AND pm.provider_id = m.provider_id
                        AND pm.internal_id <> m.id
                  )
                GROUP BY m.series
                ORDER BY live_count DESC, upcoming_count DESC, match_count DESC, m.series ASC
                LIMIT :limit
                """;
        MapSqlParameterSource aggregateParams = new MapSqlParameterSource("limit", safeLimit);
        appendActiveFreshnessParams(aggregateParams, Instant.now());
        List<CricketCompetitionSummaryProjection> rows = jdbcTemplate.query(
                sql,
                aggregateParams,
                (rs, rowNum) -> new CricketCompetitionSummaryProjection(
                        rs.getString("id"),
                        rs.getString("name"),
                        rs.getString("format"),
                        (Integer) rs.getObject("season"),
                        rs.getInt("match_count"),
                        rs.getInt("live_count"),
                        rs.getInt("upcoming_count"),
                        rs.getInt("completed_count")));
        return Optional.of(rows);
    }

    private static boolean isAllTerminal(List<CricketMatchStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return false;
        }
        for (CricketMatchStatus status : statuses) {
            if (status == null || !status.isTerminal()) {
                return false;
            }
        }
        return true;
    }

    private void appendStatusPredicates(List<CricketMatchStatus> statuses,
                                        StringBuilder where,
                                        MapSqlParameterSource params) {
        if (statuses == null || statuses.isEmpty()) {
            return;
        }
        List<String> clauses = new ArrayList<>();
        int index = 0;
        boolean needsActiveFreshness = false;
        for (CricketMatchStatus status : statuses) {
            if (status != null && status.isActivePlay()) {
                needsActiveFreshness = true;
                break;
            }
        }
        if (needsActiveFreshness) {
            appendActiveFreshnessParams(params, Instant.now());
        }
        for (CricketMatchStatus status : statuses) {
            if (status == null) {
                continue;
            }
            String clause = statusClause(status, params, "status" + index);
            if (clause != null) {
                clauses.add(clause);
            }
            index++;
        }
        if (clauses.isEmpty()) {
            return;
        }
        if (clauses.size() == 1) {
            where.append(" AND ").append(clauses.get(0));
        } else {
            where.append(" AND (").append(String.join(" OR ", clauses)).append(")");
        }
    }

    private String statusClause(CricketMatchStatus status,
                                MapSqlParameterSource params,
                                String paramName) {
        if (status == CricketMatchStatus.LIVE) {
            return """
                    (m.status IN ('LIVE', 'INNINGS_BREAK', 'DELAYED', 'INTERRUPTED', 'STUMPS')
                     AND COALESCE(m.match_phase, '') <> 'COMPLETED'
                     AND COALESCE(m.score->>'result', '') !~* '\\\\m(won by|lost by|defeated by|match drawn|test drawn|match tied|no result|abandoned|washed out|cancelled|canceled|postponed)\\\\M'
                     AND """ + activeStatusFreshnessPredicate() + ")";
        }
        if (status == CricketMatchStatus.COMPLETED) {
            return "(m.status = 'COMPLETED' OR (m.status = 'LIVE' AND m.match_phase = 'COMPLETED'))";
        }
        if (status == CricketMatchStatus.STUMPS) {
            return """
                    ((m.status = 'STUMPS' OR (m.status = 'LIVE' AND m.match_phase = 'STUMPS'))
                     AND """ + activeStatusFreshnessPredicate() + ")";
        }
        if (status == CricketMatchStatus.SCHEDULED) {
            return """
                    (m.status = 'SCHEDULED'
                     AND COALESCE(m.match_phase, '') <> 'COMPLETED'
                     AND COALESCE(m.score->>'result', '') !~* '\\\\m(won by|lost by|defeated by|match drawn|test drawn|match tied|no result|abandoned|washed out|cancelled|canceled|postponed)\\\\M')
                    """;
        }
        if (status == CricketMatchStatus.UNKNOWN) {
            return "(m.status IS NULL OR m.status = 'UNKNOWN')";
        }
        params.addValue(paramName, status.toDbStatus());
        if (status.isActivePlay()) {
            return "(m.status = :" + paramName + " AND " + activeStatusFreshnessPredicate() + ")";
        }
        return "(m.status = :" + paramName + ")";
    }

    private static void appendActiveFreshnessParams(MapSqlParameterSource params, Instant now) {
        params.addValue("statusObservedBefore",
                Timestamp.from(CricketStatusAuthority.activeObservedBefore(now)));
        params.addValue("liveObservedAfter",
                Timestamp.from(CricketStatusAuthority.observedAfter(CricketMatchStatus.LIVE, now)));
        params.addValue("inningsBreakObservedAfter",
                Timestamp.from(CricketStatusAuthority.observedAfter(CricketMatchStatus.INNINGS_BREAK, now)));
        params.addValue("delayedObservedAfter",
                Timestamp.from(CricketStatusAuthority.observedAfter(CricketMatchStatus.DELAYED, now)));
        params.addValue("interruptedObservedAfter",
                Timestamp.from(CricketStatusAuthority.observedAfter(CricketMatchStatus.INTERRUPTED, now)));
        params.addValue("stumpsObservedAfter",
                Timestamp.from(CricketStatusAuthority.observedAfter(CricketMatchStatus.STUMPS, now)));
    }

    /**
     * Active statuses are only visible when backed by a recent authoritative
     * provider observation using the per-status freshness window from
     * {@link com.earthpulse.api.cricket.model.CricketFreshnessPolicy}. Legacy
     * rows with NULL provenance stay excluded from active lists until a provider
     * refresh writes the observation.
     */
    private static String activeStatusFreshnessPredicate() {
        return "(m.status_observed_at IS NOT NULL AND m.status_provider IS NOT NULL "
                + "AND m.status_observed_at <= :statusObservedBefore "
                + "AND m.status_observed_at >= CAST(CASE "
                + "WHEN m.status = 'LIVE' AND m.match_phase = 'STUMPS' THEN :stumpsObservedAfter "
                + "WHEN m.status = 'LIVE' THEN :liveObservedAfter "
                + "WHEN m.status = 'INNINGS_BREAK' THEN :inningsBreakObservedAfter "
                + "WHEN m.status = 'DELAYED' THEN :delayedObservedAfter "
                + "WHEN m.status = 'INTERRUPTED' THEN :interruptedObservedAfter "
                + "WHEN m.status = 'STUMPS' THEN :stumpsObservedAfter "
                + "ELSE :liveObservedAfter END AS TIMESTAMPTZ))";
    }

    private void appendFilterPredicates(CricketMatchFilter filter,
                                        StringBuilder where,
                                        MapSqlParameterSource params) {
        List<CricketMatchFormat> formats = filter.effectiveFormats();
        if (!formats.isEmpty()) {
            params.addValue("formats", formats.stream().map(CricketMatchFormat::name).toList());
            where.append(" AND m.format IN (:formats)");
        }
        ZoneId zone = filter.resolvedZoneId();
        if (filter.from() != null) {
            OffsetDateTime fromStart = filter.from().atStartOfDay(zone).toOffsetDateTime();
            params.addValue("fromStart", Timestamp.from(fromStart.toInstant()));
            where.append(" AND m.scheduled_at >= :fromStart");
        }
        if (filter.to() != null) {
            OffsetDateTime toExclusive = filter.to().plusDays(1).atStartOfDay(zone).toOffsetDateTime();
            params.addValue("toExclusive", Timestamp.from(toExclusive.toInstant()));
            where.append(" AND m.scheduled_at < :toExclusive");
        }
        if (hasText(filter.series())) {
            String trimmed = filter.series().trim();
            params.addValue("seriesExact", trimmed);
            params.addValue("seriesLike", "%" + escapeLike(trimmed.toLowerCase(Locale.ROOT)) + "%");
            where.append(" AND (m.series_id = :seriesExact OR LOWER(COALESCE(m.series, '')) LIKE :seriesLike ESCAPE '\\')");
        }
        if (hasText(filter.team())) {
            String trimmed = filter.team().trim();
            params.addValue("teamExact", trimmed);
            params.addValue("teamLike", "%" + escapeLike(trimmed.toLowerCase(Locale.ROOT)) + "%");
            where.append(" AND (m.home_team_id = :teamExact OR m.away_team_id = :teamExact OR LOWER(COALESCE(m.teams::text, '')) LIKE :teamLike ESCAPE '\\')");
        }
        if (filter.indiaOnly() != null) {
            params.addValue("indiaOnly", filter.indiaOnly());
            where.append(" AND m.is_india_match = :indiaOnly");
        }
        if (hasText(filter.indiaCategory())) {
            String upper = filter.indiaCategory().trim().toUpperCase(Locale.ROOT);
            if ("NATIONAL_TEAMS".equals(upper)) {
                where.append(" AND m.is_india_match = TRUE AND UPPER(COALESCE(m.india_category, '')) IN ('MENS_INTERNATIONAL', 'WOMENS_INTERNATIONAL', 'YOUTH_U19', 'INDIA_A')");
            } else if ("U19_INDIA_A".equals(upper)) {
                where.append(" AND m.is_india_match = TRUE AND UPPER(COALESCE(m.india_category, '')) IN ('YOUTH_U19', 'INDIA_A')");
            } else {
                params.addValue("indiaCategoryUpper", upper);
                where.append(" AND m.is_india_match = TRUE AND UPPER(COALESCE(m.india_category, '')) = :indiaCategoryUpper");
            }
        }
        if (hasText(filter.category())) {
            String upper = filter.category().trim().toUpperCase(Locale.ROOT);
            if ("U19_INDIA_A".equals(upper)) {
                where.append(" AND (UPPER(COALESCE(m.category, '')) = 'YOUTH' OR UPPER(COALESCE(m.india_category, '')) IN ('YOUTH_U19', 'INDIA_A'))");
            } else if ("NATIONAL_TEAMS".equals(upper)) {
                where.append(" AND UPPER(COALESCE(m.scope, '')) = 'INTERNATIONAL' AND UPPER(COALESCE(m.india_category, '')) NOT IN ('DOMESTIC_INDIA', 'FRANCHISE_INDIA')");
            } else {
                params.addValue("categoryUpper", upper);
                where.append(" AND (UPPER(COALESCE(m.category, '')) = :categoryUpper OR UPPER(COALESCE(m.india_category, '')) = :categoryUpper)");
            }
        }
        if (hasText(filter.scope())) {
            String upper = filter.scope().trim().toUpperCase(Locale.ROOT);
            params.addValue("scopeUpper", upper);
            where.append(" AND UPPER(COALESCE(m.scope, '')) = :scopeUpper");
        }
        if (hasText(filter.query())) {
            appendSearchPredicate(where, params, filter.query());
        }
        if (Boolean.TRUE.equals(filter.excludeOverdue()) || Boolean.TRUE.equals(filter.overdueOnly())) {
            Instant overdueCutoff = Instant.now().minus(CricketMatchFilter.OVERDUE_GRACE);
            params.addValue("overdueCutoff", Timestamp.from(overdueCutoff));
            if (Boolean.TRUE.equals(filter.overdueOnly()) && !Boolean.TRUE.equals(filter.excludeOverdue())) {
                where.append(" AND m.status = 'SCHEDULED' AND m.scheduled_at IS NOT NULL AND m.scheduled_at < :overdueCutoff");
            } else if (Boolean.TRUE.equals(filter.excludeOverdue()) && !Boolean.TRUE.equals(filter.overdueOnly())) {
                where.append(" AND NOT (m.status = 'SCHEDULED' AND m.scheduled_at IS NOT NULL AND m.scheduled_at < :overdueCutoff)");
            } else {
                where.append(" AND 1 = 0");
            }
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void appendSearchPredicate(StringBuilder where,
                                              MapSqlParameterSource params,
                                              String rawQuery) {
        CricketSearchSpec spec = CricketSearchSpec.parse(rawQuery);
        if (spec.isEmpty()) {
            return;
        }
        String teamNormExpr = "REGEXP_REPLACE(LOWER(COALESCE(m.headline, '') || ' ' || COALESCE(m.teams::text, '')), '[^a-z0-9]+', ' ', 'g')";
        String allNormExpr = "REGEXP_REPLACE(LOWER(COALESCE(m.headline, '') || ' ' || COALESCE(m.series, '') || ' ' || COALESCE(m.venue, '') || ' ' || COALESCE(m.teams::text, '')), '[^a-z0-9]+', ' ', 'g')";
        String targetExpr = spec.isVersusQuery() ? teamNormExpr : allNormExpr;

        List<String> groupClauses = new ArrayList<>();
        for (int i = 0; i < spec.groups().size(); i++) {
            groupClauses.add(buildSearchGroupSqlClause("qGrp" + i, targetExpr, spec.groups().get(i), params));
        }
        String joinedGroups = String.join(" AND ", groupClauses);

        if (!spec.isVersusQuery() && spec.wholePhraseGroup() != null && spec.groups().size() > 1) {
            String wholeClause = buildSearchGroupSqlClause("qWhole", targetExpr, spec.wholePhraseGroup(), params);
            where.append(" AND (").append(wholeClause).append(" OR (").append(joinedGroups).append("))");
        } else {
            where.append(" AND (").append(joinedGroups).append(")");
        }
    }

    private static String buildSearchGroupSqlClause(String prefix,
                                                    String targetExpr,
                                                    CricketSearchSpec.SearchGroup group,
                                                    MapSqlParameterSource params) {
        String regexParam = prefix + "Regex";
        String codesParam = prefix + "Codes";
        params.addValue(regexParam, group.postgresRegex());
        params.addValue(codesParam, group.exactCodes());

        return "((" + targetExpr + " ~* :" + regexParam + ")"
                + " OR EXISTS ("
                + "SELECT 1 FROM cricket_teams t "
                + "WHERE t.id IN (m.home_team_id, m.away_team_id) "
                + "AND ("
                + "REGEXP_REPLACE(LOWER(COALESCE(t.short_name, '')), '[^a-z0-9]+', ' ', 'g') IN (:" + codesParam + ") "
                + "OR REGEXP_REPLACE(LOWER(COALESCE(t.canonical_name, '')), '[^a-z0-9]+', ' ', 'g') ~* :" + regexParam + " "
                + "OR EXISTS ("
                + "SELECT 1 FROM cricket_team_aliases a "
                + "WHERE a.team_id = t.id "
                + "AND (a.alias_key IN (:" + codesParam + ") OR a.alias_key ~* :" + regexParam + ")"
                + ")"
                + ")"
                + "))";
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static OffsetDateTime toOffsetDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record RowWithTotal(CricketMatchSummaryProjection projection, long totalCount) {
    }
}
