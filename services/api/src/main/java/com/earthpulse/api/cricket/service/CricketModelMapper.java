package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketLinescore;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketPlayerCoverage;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScoreState;
import com.earthpulse.api.cricket.model.CricketScoreValidator;
import com.earthpulse.api.cricket.model.CricketTimeContract;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketSeries;
import com.earthpulse.api.cricket.model.CricketSeriesStatus;
import com.earthpulse.api.cricket.model.PlayerFormatSummary;
import com.earthpulse.api.cricket.model.PlayerSummary;
import com.earthpulse.api.cricket.model.PlayerStat;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchSummaryProjection;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/**
 * Shared stateless model conversions and defensive JSON helpers used cleanly
 * across cricket read and refresh services without duplicating parsing logic.
 */
final class CricketModelMapper {

    static final java.time.Duration SCHEDULED_OVERDUE_GRACE = CricketMatchFilter.OVERDUE_GRACE;

    private static final TypeReference<List<TeamRef>> TEAM_REF_LIST = new TypeReference<>() { };
    private static final TypeReference<List<CricketInnings>> INNINGS_LIST = new TypeReference<>() { };
    private static final TypeReference<CricketScore> SCORE_TYPE = new TypeReference<>() { };
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };
    private static final TypeReference<List<PlayerSummary>> SUMMARY_LIST = new TypeReference<>() { };
    private static final TypeReference<List<PlayerFormatSummary>> FORMAT_LIST = new TypeReference<>() { };
    private static final TypeReference<CricketLinescore> LINESCORE_TYPE = new TypeReference<>() { };

    private CricketModelMapper() {
    }

    static CricketMatch toModel(CricketMatchEntity entity, ObjectMapper objectMapper) {
        List<TeamRef> teams = parseJson(objectMapper, entity.getTeams(), TEAM_REF_LIST);
        CricketScore score = parseScore(objectMapper, entity.getScore());
        List<CricketInnings> innings = parseJson(objectMapper, entity.getInnings(), INNINGS_LIST);
        CricketLinescore linescore = parseJson(objectMapper, entity.getLinescore(), LINESCORE_TYPE);
        CricketStatusNormalizer.NormalizedStatus normalized = CricketStatusNormalizer.normalizeStored(
                entity.getStatus(), entity.getMatchPhase(), score);
        java.time.OffsetDateTime scheduledAtUtc = CricketTimeContract.normalizeUtc(entity.getScheduledAt());
        return new CricketMatch(
                entity.getId(),
                entity.getHeadline(),
                teams == null ? List.of() : teams,
                entity.getFormat() == null ? null : CricketMatchFormat.from(entity.getFormat()),
                entity.getSeries(),
                entity.getVenue(),
                scheduledAtUtc,
                normalized.status(),
                score,
                innings == null ? List.of() : innings,
                Boolean.TRUE.equals(entity.getScorecardAvailable()),
                toProvider(entity.getPrimaryProvider()),
                entity.getMatchPhase(),
                entity.getCategory(),
                entity.getScope(),
                Boolean.valueOf(entity.isIndiaMatch()),
                entity.getIndiaCategory(),
                computeOverdueFlag(normalized.status(), scheduledAtUtc),
                entity.getRound(),
                linescore,
                entity.getStatusObservedAt(),
                toProvider(entity.getStatusProvider()),
                null,
                CricketTimeContract.normalizeUtc(entity.getActualStartAt()),
                CricketTimeContract.DISPLAY_TIMEZONE,
                CricketTimeContract.DISPLAY_TIMEZONE_LABEL,
                CricketTimeContract.normalizeVenueTimezone(entity.getVenueTimezone()),
                null);
    }

    static CricketMatch toModel(CricketMatchSummaryProjection row, ObjectMapper objectMapper) {
        List<TeamRef> teams = parseJson(objectMapper, row.teamsJson(), TEAM_REF_LIST);
        CricketScore score = parseScore(objectMapper, row.scoreJson());
        List<CricketInnings> innings = parseJson(objectMapper, row.compactInningsJson(), INNINGS_LIST);
        CricketStatusNormalizer.NormalizedStatus normalized = CricketStatusNormalizer.normalizeStored(
                row.status(), row.matchPhase(), score);
        java.time.OffsetDateTime scheduledAtUtc = CricketTimeContract.normalizeUtc(row.scheduledAt());
        return new CricketMatch(
                row.id(),
                row.headline(),
                teams == null ? List.of() : teams,
                row.format() == null ? null : CricketMatchFormat.from(row.format()),
                row.series(),
                row.venue(),
                scheduledAtUtc,
                normalized.status(),
                score,
                innings == null ? List.of() : innings,
                row.scorecardAvailable(),
                toProvider(row.primaryProvider()),
                row.matchPhase(),
                row.category(),
                row.scope(),
                Boolean.valueOf(row.indiaMatch()),
                row.indiaCategory(),
                computeOverdueFlag(normalized.status(), scheduledAtUtc),
                null,
                null,
                row.statusObservedAt(),
                toProvider(row.statusProvider()),
                null,
                CricketTimeContract.normalizeUtc(row.actualStartAt()),
                CricketTimeContract.DISPLAY_TIMEZONE,
                CricketTimeContract.DISPLAY_TIMEZONE_LABEL,
                CricketTimeContract.normalizeVenueTimezone(row.venueTimezone()),
                null);
    }

    private static Boolean computeOverdueFlag(CricketMatchStatus status, java.time.OffsetDateTime scheduledAt) {
        if (status != CricketMatchStatus.SCHEDULED || scheduledAt == null) {
            return null;
        }
        return scheduledAt.toInstant().isBefore(java.time.Instant.now().minus(SCHEDULED_OVERDUE_GRACE))
                ? Boolean.TRUE
                : null;
    }

    static CricketMatchStatus effectiveEntityStatus(CricketMatchEntity entity, ObjectMapper objectMapper) {
        CricketScore score = parseScore(objectMapper, entity.getScore());
        return CricketStatusNormalizer.normalizeStored(entity.getStatus(), entity.getMatchPhase(), score).status();
    }

    static CricketScoreState toScoreState(CricketLiveStateEntity entity) {
        return new CricketScoreState(
                entity.getInningsId(),
                entity.getRuns(),
                entity.getWickets(),
                entity.getOvers(),
                entity.getRunRate(),
                entity.getTarget(),
                entity.getRequiredRunRate(),
                CricketMatchStatus.fromStored(entity.getMatchStatus(), null),
                toProvider(entity.getProvider()),
                entity.getProviderRecordedAt(),
                entity.getFetchedAt(),
                entity.getUpdatedAt(),
                CricketAvailability.from(entity.getDataAvailability()),
                entity.getBattingTeam(),
                entity.getDlsTarget(),
                entity.getResultMethod(),
                entity.getInningsNumber(),
                entity.getMatchPhase());
    }

    /**
     * Prevents cross-provider live-state rows from being mixed in one response.
     * Big Balls state is authoritative when present; a Big Balls-primary match
     * never presents secondary-provider rows as its canonical live situation.
     */
    static List<CricketScoreState> selectConsistentLiveState(List<CricketScoreState> states,
                                                             CricketProvider primaryProvider) {
        if (states == null || states.isEmpty()) {
            return List.of();
        }
        boolean hasBigBalls = states.stream().anyMatch(s -> s.provider() == CricketProvider.BIGBALLS);
        if (hasBigBalls) {
            return states.stream().filter(s -> s.provider() == CricketProvider.BIGBALLS).toList();
        }
        if (primaryProvider == CricketProvider.BIGBALLS) {
            return List.of();
        }
        return List.copyOf(states);
    }

    static CricketScorecard toScorecard(CricketScorecardEntity entity, ObjectMapper objectMapper) {
        List<CricketInnings> innings = parseJson(objectMapper, entity.getInnings(), INNINGS_LIST);
        return new CricketScorecard(
                entity.getMatchId(),
                CricketAvailability.from(entity.getAvailability()),
                innings == null ? List.of() : innings);
    }

    static boolean hasValidInnings(CricketScorecardEntity entity, ObjectMapper objectMapper) {
        if (entity == null || CricketAvailability.from(entity.getAvailability()) != CricketAvailability.AVAILABLE) {
            return false;
        }
        List<CricketInnings> parsed = parseJson(objectMapper, entity.getInnings(), INNINGS_LIST);
        return parsed != null && !parsed.isEmpty();
    }

    static boolean isNotStartedMatch(CricketMatchStatus status) {
        return status == CricketMatchStatus.SCHEDULED
                || status == CricketMatchStatus.POSTPONED
                || status == CricketMatchStatus.CANCELLED;
    }

    static CricketSeries toModel(CricketSeriesEntity entity) {
        return new CricketSeries(
                entity.getId(),
                entity.getName(),
                entity.getFormat() == null ? null : CricketMatchFormat.from(entity.getFormat()),
                entity.getSeason(),
                entity.getMatchCount(),
                entity.getStatus() == null
                        ? CricketSeriesStatus.ACTIVE : CricketSeriesStatus.valueOf(entity.getStatus()));
    }

    static CricketPlayer toModel(CricketPlayerEntity entity, ObjectMapper objectMapper) {
        Map<String, Object> profile = parseJson(objectMapper, entity.getProfile(), MAP_TYPE);
        List<PlayerSummary> summary = parseJson(objectMapper, entity.getSummary(), SUMMARY_LIST);
        Map<String, Object> safeProfile = profile == null ? Map.of() : profile;
        List<PlayerSummary> safeSummary = summary == null ? List.of() : summary;
        List<PlayerFormatSummary> formats = parseFormats(objectMapper, safeProfile);
        return new CricketPlayer(entity.getId(), entity.getName(), entity.getTeam(),
                safeProfile, safeSummary,
                toProvider(entity.getProvider()),
                coverageOf(safeProfile, safeSummary, formats, entity.getUpdatedAt()),
                formats,
                null);
    }

    /**
     * Per-format career breakdown stored inside the provider profile document.
     */
    private static List<PlayerFormatSummary> parseFormats(ObjectMapper objectMapper, Map<String, Object> profile) {
        Object raw = profile.get("formats");
        if (raw == null) {
            return List.of();
        }
        try {
            String json = objectMapper.writeValueAsString(raw);
            List<PlayerFormatSummary> formats = objectMapper.readValue(json, FORMAT_LIST);
            return formats == null ? List.of() : formats;
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * Derives coverage strictly from fields actually persisted from the
     * provider. Missing scopes remain false and are never estimated.
     */
    static CricketPlayerCoverage coverageOf(Map<String, Object> profile,
                                            List<PlayerSummary> summary,
                                            java.time.Instant updatedAt) {
        return coverageOf(profile, summary, List.of(), updatedAt);
    }

    /**
     * Derives coverage from the stored profile, the legacy summary and the
     * per-format career breakdown. Missing scopes remain false and are never
     * estimated.
     */
    static CricketPlayerCoverage coverageOf(Map<String, Object> profile,
                                            List<PlayerSummary> summary,
                                            List<PlayerFormatSummary> formats,
                                            java.time.Instant updatedAt) {
        boolean carBat = isNonEmptyMap(profile.get("batting"));
        boolean carBowl = isNonEmptyMap(profile.get("bowling"));
        boolean career = isNonEmptyMap(profile.get("career")) || carBat || carBowl;
        boolean hasSeasonGroups = summary.stream().anyMatch(group -> group.year() != null);
        boolean battersFromSummary = false;
        boolean bowlersFromSummary = false;
        boolean summaryStats = false;
        for (PlayerSummary group : summary) {
            if (group.statistics() == null) {
                continue;
            }
            for (PlayerStat stat : group.statistics()) {
                if (stat == null) {
                    continue;
                }
                summaryStats = true;
                String name = stat.displayName() == null ? "" : stat.displayName().toLowerCase(java.util.Locale.ROOT);
                if (name.contains("bat") || name.contains("run")) {
                    battersFromSummary = true;
                }
                if (name.contains("bowl") || name.contains("wicket") || name.contains("econ")) {
                    bowlersFromSummary = true;
                }
            }
        }
        boolean formatBatting = false;
        boolean formatBowling = false;
        boolean formatStats = false;
        boolean formatYears = false;
        if (formats != null) {
            for (PlayerFormatSummary format : formats) {
                if (format == null) {
                    continue;
                }
                if (!format.safeBatting().isEmpty()) {
                    formatBatting = true;
                    formatStats = true;
                }
                if (!format.safeBowling().isEmpty()) {
                    formatBowling = true;
                    formatStats = true;
                }
                if (!format.safeFielding().isEmpty()) {
                    formatStats = true;
                }
                formatYears = formatYears
                        || format.safeBatting().stream().anyMatch(group -> group.year() != null)
                        || format.safeBowling().stream().anyMatch(group -> group.year() != null)
                        || format.safeFielding().stream().anyMatch(group -> group.year() != null);
            }
        }
        boolean batting = carBat || battersFromSummary || formatBatting;
        boolean bowling = carBowl || bowlersFromSummary || formatBowling;
        boolean providerStats = career || summaryStats || formatStats;
        boolean seasonBreakdown = (hasSeasonGroups && summaryStats) || (formatYears && formatStats);
        CricketPlayerCoverage.Scope scope;
        if (career || formatBatting || formatBowling) {
            scope = CricketPlayerCoverage.Scope.CAREER;
        } else if (summaryStats || formatStats) {
            scope = CricketPlayerCoverage.Scope.SEASON;
        } else {
            scope = CricketPlayerCoverage.Scope.NONE;
        }
        return new CricketPlayerCoverage(scope, providerStats, batting, bowling,
                seasonBreakdown, false, !providerStats, updatedAt);
    }

    private static boolean isNonEmptyMap(Object value) {
        return value instanceof Map<?, ?> map && !map.isEmpty();
    }

    static CricketProvider toProvider(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return CricketProvider.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static CricketScore parseScore(ObjectMapper objectMapper, String json) {
        return CricketScoreValidator.sanitize(parseJson(objectMapper, json, SCORE_TYPE));
    }

    static <T> T parseJson(ObjectMapper objectMapper, String json, TypeReference<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            return null;
        }
    }

    static String toJson(ObjectMapper objectMapper, Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }
}
