package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.entity.CricketStandingEntity;
import com.earthpulse.api.cricket.model.CricketCompetition;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPagination;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketSeries;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.model.TeamStanding;
import com.earthpulse.api.cricket.repository.CricketCompetitionSummaryProjection;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Database-first read service for cricket series, competition aggregations,
 * and league standings. Uses SQL aggregations and shared caching without
 * blocking HTTP reads on upstream provider requests.
 */
@Service
public class CricketSeriesReadService {

    private static final int MAX_LIMIT = 50;
    private static final Duration SERIES_SOFT_TTL = Duration.ofSeconds(60);
    private static final Duration SERIES_HARD_TTL = Duration.ofMinutes(15);
    private static final Duration COMPETITIONS_SOFT_TTL = Duration.ofSeconds(30);
    private static final Duration COMPETITIONS_HARD_TTL = Duration.ofMinutes(10);
    private static final Duration STANDINGS_SOFT_TTL = Duration.ofSeconds(60);
    private static final Duration STANDINGS_HARD_TTL = Duration.ofMinutes(30);
    private static final Duration CATALOG_DB_STALE_THRESHOLD = Duration.ofMinutes(60);

    private static final TypeReference<List<TeamStanding>> STANDING_LIST = new TypeReference<>() { };

    private final CricketSeriesRepository seriesRepository;
    private final CricketMatchRepository matchRepository;
    private final CricketStandingRepository standingRepository;
    private final CricketCacheService cacheService;
    private final CricketMatchRefreshService refreshService;
    private final CricketProviderHealthService healthService;
    private final ObjectMapper objectMapper;
    private CricketDiscoveryCheckpointService checkpointService;

    @Autowired
    public CricketSeriesReadService(CricketSeriesRepository seriesRepository,
                                    CricketMatchRepository matchRepository,
                                    CricketStandingRepository standingRepository,
                                    CricketCacheService cacheService,
                                    CricketMatchRefreshService refreshService,
                                    CricketProviderHealthService healthService,
                                    ObjectMapper objectMapper) {
        this.seriesRepository = seriesRepository;
        this.matchRepository = matchRepository;
        this.standingRepository = standingRepository;
        this.cacheService = cacheService;
        this.refreshService = refreshService;
        this.healthService = healthService;
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setCheckpointService(CricketDiscoveryCheckpointService checkpointService) {
        this.checkpointService = checkpointService;
    }

    public CricketResponse<List<CricketSeries>> getSeries(int limit) {
        return getSeries(limit, 0);
    }

    public CricketResponse<List<CricketSeries>> getSeries(int limit, int page) {
        int safeLimit = clamp(limit);
        int safePage = Math.max(0, Math.min(page, 1000));
        String cacheKey = "read:series:" + safeLimit + ":" + safePage;

        CricketCacheService.CachedResult<SeriesSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                SERIES_SOFT_TTL,
                SERIES_HARD_TTL,
                () -> loadSeriesFromDb(safeLimit, safePage),
                () -> triggerSeriesRefresh(safeLimit));
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadSeriesFromDb(safeLimit, safePage),
                    CricketCacheService.CacheState.MISS,
                    Instant.now());
        }

        SeriesSnapshot snapshot = cached.value();
        boolean staleDb = snapshot.series().isEmpty()
                || isOlderThan(snapshot.lastUpdatedAt(), CATALOG_DB_STALE_THRESHOLD);
        if (staleDb) {
            triggerSeriesRefresh(safeLimit);
        }

        boolean down = isProviderDown(CricketProvider.BIGBALLS);
        List<String> unavailable = down ? List.of(CricketProvider.BIGBALLS.name()) : List.of();
        boolean stale = !snapshot.series().isEmpty()
                && (cached.state() == CricketCacheService.CacheState.STALE || (staleDb && down));
        CricketDataFreshness freshness = snapshot.series().isEmpty() && down
                ? CricketDataFreshness.UNAVAILABLE
                : (stale ? CricketDataFreshness.STALE
                : (cached.hit() ? CricketDataFreshness.CACHED : CricketDataFreshness.FRESH));
        return new CricketResponse<>(
                snapshot.series(),
                CricketDataStatus.of(down, stale, unavailable, Instant.now(), freshness,
                        snapshot.lastUpdatedAt(), List.of(CricketProvider.BIGBALLS.name()),
                        snapshot.series().isEmpty() ? (down ? "UNAVAILABLE" : "EMPTY") : "AVAILABLE"),
                snapshot.pagination());
    }

    public CricketResponse<List<CricketCompetition>> getCompetitions(int limit) {
        int safeLimit = clamp(limit);
        String cacheKey = "read:competitions:" + safeLimit;

        CricketCacheService.CachedResult<List<CricketCompetition>> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                COMPETITIONS_SOFT_TTL,
                COMPETITIONS_HARD_TTL,
                () -> loadCompetitionsFromDb(safeLimit),
                null);
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadCompetitionsFromDb(safeLimit),
                    CricketCacheService.CacheState.MISS,
                    Instant.now());
        }

        List<CricketCompetition> competitions = cached.value();
        CricketDataFreshness freshness = cached.hit()
                ? CricketDataFreshness.CACHED : CricketDataFreshness.FRESH;
        return new CricketResponse<>(
                competitions,
                CricketDataStatus.of(false, false, List.of(), Instant.now(), freshness,
                        Instant.now(), List.of(), competitions.isEmpty() ? "EMPTY" : "AVAILABLE"));
    }

    public CricketResponse<CricketStanding> getStandings(String leagueId, Integer season) {
        int resolvedSeason = season == null
                ? OffsetDateTime.now(ZoneOffset.UTC).getYear()
                : season;
        String cacheKey = "read:standings:" + leagueId + ":" + resolvedSeason;

        CricketCacheService.CachedResult<StandingsSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                STANDINGS_SOFT_TTL,
                STANDINGS_HARD_TTL,
                () -> loadStandingsFromDb(leagueId, resolvedSeason),
                () -> triggerStandingsRefresh(leagueId, resolvedSeason));
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadStandingsFromDb(leagueId, resolvedSeason),
                    CricketCacheService.CacheState.MISS,
                    Instant.now());
        }

        StandingsSnapshot snapshot = cached.value();
        boolean staleDb = !snapshot.present()
                || isOlderThan(snapshot.lastUpdatedAt(), CATALOG_DB_STALE_THRESHOLD);
        if (staleDb) {
            triggerStandingsRefresh(leagueId, resolvedSeason);
        }

        boolean down = isProviderDown(CricketProvider.HIGHLIGHTLY) || isStandingsUnsupported();
        List<String> unavailable = down ? List.of(CricketProvider.HIGHLIGHTLY.name()) : List.of();
        boolean stale = snapshot.present()
                && (cached.state() == CricketCacheService.CacheState.STALE || (staleDb && down));
        CricketDataFreshness freshness;
        String availability;
        if (!snapshot.present()) {
            freshness = CricketDataFreshness.UNAVAILABLE;
            availability = down ? "UNAVAILABLE" : "PENDING";
        } else if (stale) {
            freshness = CricketDataFreshness.STALE;
            availability = "AVAILABLE";
        } else {
            freshness = cached.hit() ? CricketDataFreshness.CACHED : CricketDataFreshness.FRESH;
            availability = "AVAILABLE";
        }

        return new CricketResponse<>(
                snapshot.standing(),
                CricketDataStatus.of(down, stale, unavailable, Instant.now(), freshness,
                        snapshot.lastUpdatedAt(), List.of(CricketProvider.HIGHLIGHTLY.name()), availability));
    }

    private SeriesSnapshot loadSeriesFromDb(int safeLimit, int safePage) {
        Page<CricketSeriesEntity> page = seriesRepository.findAllByOrderBySeasonDescNameAsc(
                PageRequest.of(safePage, safeLimit));
        if (page != null) {
            List<CricketSeries> rows = page.getContent().stream()
                    .map(CricketModelMapper::toModel)
                    .toList();
            Instant lastUpdated = page.getContent().stream()
                    .map(CricketSeriesEntity::getUpdatedAt)
                    .filter(Objects::nonNull)
                    .max(Comparator.naturalOrder())
                    .orElse(null);
            return new SeriesSnapshot(rows, CricketPagination.of(safePage, safeLimit, page.getTotalElements()),
                    lastUpdated);
        }
        List<CricketSeriesEntity> fallback = seriesRepository.findAllByOrderBySeasonDescNameAsc();
        int from = Math.min(fallback.size(), safePage * safeLimit);
        int to = Math.min(fallback.size(), from + safeLimit);
        List<CricketSeries> rows = fallback.subList(from, to).stream()
                .map(CricketModelMapper::toModel)
                .toList();
        Instant lastUpdated = fallback.stream()
                .map(CricketSeriesEntity::getUpdatedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
        return new SeriesSnapshot(rows, CricketPagination.of(safePage, safeLimit, fallback.size()), lastUpdated);
    }

    private List<CricketCompetition> loadCompetitionsFromDb(int safeLimit) {
        Optional<List<CricketCompetitionSummaryProjection>> projected =
                matchRepository.aggregateCompetitions(safeLimit);
        if (projected != null && projected.isPresent()) {
            List<CricketCompetition> raw = projected.get().stream()
                    .map(row -> new CricketCompetition(
                            row.id(),
                            row.name(),
                            row.format() == null ? null : CricketMatchFormat.from(row.format()),
                            row.season(),
                            row.matchCount(),
                            row.liveCount(),
                            row.upcomingCount(),
                            row.completedCount()))
                    .toList();
            return ensureUniqueCompetitionIds(raw);
        }
        return loadCompetitionsJpaFallback(safeLimit);
    }

    private static List<CricketCompetition> ensureUniqueCompetitionIds(List<CricketCompetition> competitions) {
        if (competitions.isEmpty()) {
            return competitions;
        }
        Set<String> seenIds = new HashSet<>(competitions.size());
        List<CricketCompetition> deduplicated = new ArrayList<>(competitions.size());
        for (CricketCompetition comp : competitions) {
            String baseId = comp.id() != null && !comp.id().isBlank()
                    ? comp.id()
                    : stableCompetitionId(comp.name());
            String resolvedId = seenIds.add(baseId)
                    ? baseId
                    : baseId + ":" + shortHash(comp.name());
            while (!seenIds.add(resolvedId) && !resolvedId.equals(baseId)) {
                resolvedId = resolvedId + ":x";
            }
            deduplicated.add(resolvedId.equals(comp.id())
                    ? comp
                    : new CricketCompetition(resolvedId, comp.name(), comp.format(), comp.season(),
                    comp.matchCount(), comp.liveCount(), comp.upcomingCount(), comp.completedCount()));
        }
        return List.copyOf(deduplicated);
    }

    private static String stableCompetitionId(String name) {
        return "comp:" + shortHash(name);
    }

    private static String shortHash(String raw) {
        String normalized = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(normalized.hashCode());
        }
    }

    private List<CricketCompetition> loadCompetitionsJpaFallback(int safeLimit) {
        List<CricketMatchEntity> entities = matchRepository.findAllByOrderByScheduledAtAsc();
        Map<String, CricketSeriesEntity> seriesByName = new LinkedHashMap<>();
        for (CricketSeriesEntity series : seriesRepository.findAllByOrderBySeasonDescNameAsc()) {
            if (series.getName() != null && !series.getName().isBlank()) {
                seriesByName.putIfAbsent(series.getName().trim().toLowerCase(Locale.ROOT), series);
            }
        }

        Map<String, CompetitionAccumulator> byName = new LinkedHashMap<>();
        for (CricketMatchEntity entity : entities) {
            String name = entity.getSeries();
            if (name == null || name.isBlank()) {
                continue;
            }
            String trimmedName = name.trim();
            CompetitionAccumulator acc = byName.computeIfAbsent(trimmedName,
                    key -> new CompetitionAccumulator(key, seriesByName.get(key.toLowerCase(Locale.ROOT))));
            CricketMatchStatus effectiveStatus = CricketModelMapper.toModel(entity, objectMapper).status();
            acc.add(entity, effectiveStatus);
        }

        return byName.values().stream()
                .map(CompetitionAccumulator::toModel)
                .sorted((left, right) -> {
                    if (left.liveCount() != right.liveCount()) {
                        return Integer.compare(right.liveCount(), left.liveCount());
                    }
                    if (left.upcomingCount() != right.upcomingCount()) {
                        return Integer.compare(right.upcomingCount(), left.upcomingCount());
                    }
                    if (left.matchCount() != right.matchCount()) {
                        return Integer.compare(right.matchCount(), left.matchCount());
                    }
                    return left.name().compareToIgnoreCase(right.name());
                })
                .limit(safeLimit)
                .toList();
    }

    private StandingsSnapshot loadStandingsFromDb(String leagueId, int resolvedSeason) {
        Optional<CricketStandingEntity> stored = standingRepository.findByLeagueIdAndSeason(leagueId, resolvedSeason);
        if (stored.isEmpty()) {
            return new StandingsSnapshot(new CricketStanding(leagueId, resolvedSeason, List.of()), false, null);
        }
        CricketStandingEntity entity = stored.get();
        List<TeamStanding> standings = CricketModelMapper.parseJson(objectMapper, entity.getStandings(), STANDING_LIST);
        return new StandingsSnapshot(
                new CricketStanding(leagueId, resolvedSeason, standings == null ? List.of() : standings),
                true,
                entity.getUpdatedAt());
    }

    private void triggerSeriesRefresh(int limit) {
        if (refreshService != null) {
            refreshService.triggerSeriesRefreshIfDue(limit);
        }
    }

    private void triggerStandingsRefresh(String leagueId, int resolvedSeason) {
        if (refreshService != null) {
            refreshService.triggerStandingsRefreshIfDue(leagueId, resolvedSeason);
        }
    }

    private boolean isProviderDown(CricketProvider provider) {
        if (healthService == null) {
            return false;
        }
        Optional<CricketProviderHealthEntity> health = healthService.findHealth(provider);
        return health.isPresent() && "DOWN".equalsIgnoreCase(health.get().getStatus());
    }

    private boolean isStandingsUnsupported() {
        return checkpointService != null
                && checkpointService.isEndpointMarkedUnsupported("dataset:standings:HIGHLIGHTLY", Instant.now());
    }

    private static boolean isOlderThan(Instant timestamp, Duration age) {
        return timestamp == null || timestamp.plus(age).isBefore(Instant.now());
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private record SeriesSnapshot(
            List<CricketSeries> series,
            CricketPagination pagination,
            Instant lastUpdatedAt) {
    }

    private record StandingsSnapshot(
            CricketStanding standing,
            boolean present,
            Instant lastUpdatedAt) {
    }

    private static final class CompetitionAccumulator {
        private final String name;
        private final CricketSeriesEntity series;
        private int matchCount;
        private int liveCount;
        private int upcomingCount;
        private int completedCount;
        private CricketMatchFormat observedFormat;

        private CompetitionAccumulator(String name, CricketSeriesEntity series) {
            this.name = name;
            this.series = series;
        }

        private void add(CricketMatchEntity entity, CricketMatchStatus effectiveStatus) {
            matchCount++;
            if (effectiveStatus != null && effectiveStatus.isActivePlay()) {
                liveCount++;
            } else if (effectiveStatus == CricketMatchStatus.SCHEDULED) {
                upcomingCount++;
            } else if (effectiveStatus != null && effectiveStatus.isTerminal()) {
                completedCount++;
            }
            if (observedFormat == null && entity.getFormat() != null) {
                observedFormat = CricketMatchFormat.from(entity.getFormat());
            }
        }

        private CricketCompetition toModel() {
            CricketMatchFormat format = observedFormat;
            Integer season = null;
            String id = stableCompetitionId(name);
            if (series != null) {
                if (series.getFormat() != null) {
                    format = CricketMatchFormat.from(series.getFormat());
                }
                season = series.getSeason();
                id = series.getId();
            }
            return new CricketCompetition(id, name, format, season, matchCount,
                    liveCount, upcomingCount, completedCount);
        }
    }
}
