package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketFreshnessPolicy;
import com.earthpulse.api.cricket.model.CricketTimeContract;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.FeaturedMatch;
import com.earthpulse.api.cricket.model.FeaturedTeamRef;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import com.earthpulse.api.cricket.service.FeaturedMatchRanker.FeaturedCandidate;
import com.earthpulse.api.cricket.service.FeaturedMatchRanker.RankedFeaturedCandidate;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Database-first featured-match ("next big match") selection service.
 *
 * <p>Implements the approved Phase 1 specification deterministically:
 * candidates are read from PostgreSQL only, filtered and ranked by the pure
 * {@link FeaturedMatchRanker}, and served through the shared
 * {@link CricketCacheService} with a dedicated cache key that is invalidated by
 * the existing {@link CricketCacheService#invalidateMatchRelated(String)}
 * mechanism on every persisted match change (locally and cross-instance via the
 * SSE/NOTIFY bridge).</p>
 *
 * <p>Hard guarantees:</p>
 * <ul>
 *   <li>This service performs <b>zero</b> provider calls and triggers <b>no</b>
 *       background refreshes — stricter than the other read services.</li>
 *   <li>No scheduler jobs, polling loops, or quota changes are introduced.</li>
 *   <li>Selection is a pure function of persisted state plus the clock, so
 *     multiple application instances cannot produce conflicting selections;
 *     any transient cache divergence is bounded by the short TTL and resolves
 *     to the same deterministic result.</li>
 *   <li>When no candidate qualifies, the response carries a {@code null}
 *       payload with {@code availability=EMPTY} — no fixture is ever invented.</li>
 *   <li>Team logos are never exposed: the only persisted logo URLs are
 *       provider-hosted files with unverified licences, so {@code logoUrl} is
 *       always {@code null} and clients use the existing monogram treatment.</li>
 * </ul>
 */
@Service
public class FeaturedMatchService {

    /** Dedicated featured cache key; cleared by {@code invalidateMatchRelated}. */
    public static final String CACHE_KEY = "read:featured";

    /** Short soft TTL keeps timing boundaries honest without per-request ranking cost. */
    static final Duration SOFT_TTL = Duration.ofSeconds(20);
    /** Hard TTL bounds worst-case staleness when revalidation is unavailable. */
    static final Duration HARD_TTL = Duration.ofMinutes(5);
    /** Snapshot age (combined with a degraded provider) that marks the payload stale. */
    static final Duration DB_STALE_THRESHOLD = Duration.ofMinutes(15);

    public static final String DISPLAY_TIMEZONE = CricketTimeContract.DISPLAY_TIMEZONE;
    public static final String DISPLAY_TIMEZONE_LABEL = CricketTimeContract.DISPLAY_TIMEZONE_LABEL;

    private final CricketMatchRepository matchRepository;
    private final CricketTeamRepository teamRepository;
    private final CricketSeriesRepository seriesRepository;
    private final CricketProviderHealthService healthService;
    private final CricketCacheService cacheService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public FeaturedMatchService(CricketMatchRepository matchRepository,
                                CricketTeamRepository teamRepository,
                                CricketSeriesRepository seriesRepository,
                                CricketProviderHealthService healthService,
                                CricketCacheService cacheService,
                                ObjectMapper objectMapper) {
        this(matchRepository, teamRepository, seriesRepository, healthService, cacheService,
                objectMapper, Clock.systemUTC());
    }

    FeaturedMatchService(CricketMatchRepository matchRepository,
                         CricketTeamRepository teamRepository,
                         CricketSeriesRepository seriesRepository,
                         CricketProviderHealthService healthService,
                         CricketCacheService cacheService,
                         ObjectMapper objectMapper,
                         Clock clock) {
        this.matchRepository = matchRepository;
        this.teamRepository = teamRepository;
        this.seriesRepository = seriesRepository;
        this.healthService = healthService;
        this.cacheService = cacheService;
        this.objectMapper = objectMapper;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    public CricketResponse<FeaturedMatch> getFeaturedMatch() {
        CricketCacheService.CachedResult<FeaturedSelection> cached = loadSelection();
        FeaturedSelection selection = cached.value();
        // Fresh and just-loaded generations were built seconds ago and every
        // persisted material change invalidates them via
        // invalidateMatchRelated; only stale generations (soft TTL passed,
        // e.g. while a provider is degraded) pay one primary-key re-check so a
        // match that quietly turned terminal or crossed the overdue grace is
        // never served as featured.
        if (cached.state() == CricketCacheService.CacheState.STALE
                && selection != null && selectionNeedsReload(selection)) {
            cacheService.invalidate(CACHE_KEY);
            cached = loadSelection();
            selection = cached.value();
        }
        return buildResponse(cached, selection);
    }

    // ------------------------------------------------------------------
    // Selection (cached)
    // ------------------------------------------------------------------

    private CricketCacheService.CachedResult<FeaturedSelection> loadSelection() {
        CricketCacheService.CachedResult<FeaturedSelection> cached = cacheService.getStaleWhileRevalidate(
                CACHE_KEY,
                SOFT_TTL,
                HARD_TTL,
                this::loadFromDb,
                // No revalidator: featured selection must never trigger provider work.
                null);
        if (cached == null) {
            return new CricketCacheService.CachedResult<>(loadFromDb(),
                    CricketCacheService.CacheState.MISS, Instant.now());
        }
        return cached;
    }

    /**
     * DB-only selection. Never calls a provider and never schedules refreshes.
     */
    private FeaturedSelection loadFromDb() {
        Instant now = clock.instant();
        List<CricketMatchEntity> entities = matchRepository.findFeaturedCandidates(
                now.atOffset(ZoneOffset.UTC).minus(FeaturedMatchRanker.OVERDUE_GRACE),
                now.atOffset(ZoneOffset.UTC).plus(FeaturedMatchRanker.SELECTION_HORIZON),
                ACTIVE_STATUS_NAMES);
        if (entities == null || entities.isEmpty()) {
            return FeaturedSelection.empty();
        }

        Map<String, CricketMatchEntity> entityById = new LinkedHashMap<>();
        for (CricketMatchEntity entity : entities) {
            if (entity != null && entity.getId() != null) {
                entityById.putIfAbsent(entity.getId(), entity);
            }
        }

        Map<String, CricketMatch> modelById = new LinkedHashMap<>();
        List<FeaturedCandidate> candidates = new ArrayList<>(entityById.size());
        for (CricketMatchEntity entity : entityById.values()) {
            CricketMatch model = CricketModelMapper.toModel(entity, objectMapper);
            modelById.put(entity.getId(), model);
            candidates.add(toCandidate(entity, model));
        }

        List<FeaturedCandidate> enriched = enrichWithCanonicalTeams(candidates);
        List<RankedFeaturedCandidate> ranked = FeaturedMatchRanker.rankCandidates(enriched, now);
        if (ranked.isEmpty()) {
            return FeaturedSelection.empty();
        }

        RankedFeaturedCandidate best = ranked.get(0);
        CricketMatchEntity bestEntity = entityById.get(best.candidate().matchId());
        CricketMatch bestModel = modelById.get(best.candidate().matchId());
        if (bestEntity == null || bestModel == null) {
            return FeaturedSelection.empty();
        }

        List<String> providers = bestEntity.getPrimaryProvider() != null
                ? List.of(bestEntity.getPrimaryProvider())
                : (bestEntity.getProvider() == null ? List.of() : List.of(bestEntity.getProvider()));
        Integer season = bestEntity.getSeriesId() == null || bestEntity.getSeriesId().isBlank()
                ? null
                : seriesRepository.findById(bestEntity.getSeriesId())
                        .map(series -> series.getSeason())
                        .orElse(null);

        return new FeaturedSelection(
                bestModel,
                best.candidate(),
                bestEntity.getUpdatedAt(),
                season,
                providers);
    }

    private FeaturedCandidate toCandidate(CricketMatchEntity entity, CricketMatch model) {
        List<TeamRef> teams = model.teams() == null ? List.of() : model.teams();
        String homeName = teams.size() > 0 && teams.get(0) != null ? teams.get(0).name() : null;
        String awayName = teams.size() > 1 && teams.get(1) != null ? teams.get(1).name() : null;
        return new FeaturedCandidate(
                entity.getId(),
                entity.getProvider(),
                entity.getPrimaryProvider(),
                model.status(),
                entity.getScheduledAt(),
                // For active statuses this is the authoritative provider status
                // observation instant, never a generic maintenance updated_at.
                entity.getStatusObservedAt(),
                entity.getCreatedAt(),
                model.format(),
                model.series(),
                entity.getSeriesId(),
                model.venue(),
                model.headline(),
                entity.getCategory(),
                entity.getScope(),
                entity.isIndiaMatch(),
                entity.getIndiaCategory(),
                entity.getHomeTeamId(),
                entity.getAwayTeamId(),
                homeName,
                awayName,
                null,
                null,
                null);
    }

    /**
     * Resolves canonical {@code age_group} values (used by the U19/A-team tier)
     * in one batched primary-key lookup. No provider interaction.
     */
    private List<FeaturedCandidate> enrichWithCanonicalTeams(List<FeaturedCandidate> candidates) {
        Set<String> teamIds = new HashSet<>();
        for (FeaturedCandidate candidate : candidates) {
            addTeamId(teamIds, candidate.homeTeamId());
            addTeamId(teamIds, candidate.awayTeamId());
        }
        if (teamIds.isEmpty()) {
            return candidates;
        }
        Map<String, String> ageGroupById = new HashMap<>();
        Map<String, String> nameById = new HashMap<>();
        for (CricketTeamEntity team : teamRepository.findAllById(teamIds)) {
            if (team != null && team.getId() != null) {
                ageGroupById.put(team.getId(), team.getAgeGroup());
                nameById.put(team.getId(), team.getCanonicalName());
            }
        }
        List<FeaturedCandidate> enriched = new ArrayList<>(candidates.size());
        for (FeaturedCandidate candidate : candidates) {
            enriched.add(new FeaturedCandidate(
                    candidate.matchId(),
                    candidate.provider(),
                    candidate.primaryProvider(),
                    candidate.effectiveStatus(),
                    candidate.scheduledAt(),
                    candidate.updatedAt(),
                    candidate.createdAt(),
                    candidate.format(),
                    candidate.series(),
                    candidate.seriesId(),
                    candidate.venue(),
                    candidate.headline(),
                    candidate.category(),
                    candidate.scope(),
                    candidate.indiaMatch(),
                    candidate.indiaCategory(),
                    candidate.homeTeamId(),
                    candidate.awayTeamId(),
                    candidate.homeTeamName(),
                    candidate.awayTeamName(),
                    ageGroupById.get(candidate.homeTeamId()),
                    ageGroupById.get(candidate.awayTeamId()),
                    candidate.verifiedStage()));
        }
        return enriched;
    }

    private void addTeamId(Set<String> target, String teamId) {
        if (teamId != null && !teamId.isBlank()) {
            target.add(teamId);
        }
    }

    // ------------------------------------------------------------------
    // Response building
    // ------------------------------------------------------------------

    private boolean selectionNeedsReload(FeaturedSelection selection) {
        if (selection.match() == null) {
            return false;
        }
        CricketMatchEntity current = matchRepository.findById(selection.match().id()).orElse(null);
        if (current == null) {
            return true;
        }
        CricketMatchStatus effectiveNow = CricketModelMapper.effectiveEntityStatus(current, objectMapper);
        if (effectiveNow != null && effectiveNow.isTerminal()) {
            return true;
        }
        if (effectiveNow != null && effectiveNow.isActivePlay()) {
            Instant observed = current.getStatusObservedAt();
            if (observed == null || current.getStatusProvider() == null
                    || observed.isBefore(clock.instant().minus(
                            CricketFreshnessPolicy.maxAge(effectiveNow)))) {
                return true;
            }
        }
        return effectiveNow == CricketMatchStatus.SCHEDULED
                && current.getScheduledAt() != null
                && current.getScheduledAt().toInstant().isBefore(clock.instant().minus(FeaturedMatchRanker.OVERDUE_GRACE));
    }

    private CricketResponse<FeaturedMatch> buildResponse(
            CricketCacheService.CachedResult<FeaturedSelection> cached,
            FeaturedSelection selection) {
        Instant now = clock.instant();
        List<String> unavailable = currentlyDownProviders();
        boolean degraded = !unavailable.isEmpty();

        FeaturedMatch payload = null;
        if (selection != null && selection.match() != null) {
            RankedFeaturedCandidate ranked = FeaturedMatchRanker.rescore(selection.candidate(), now);
            if (ranked != null) {
                payload = toFeaturedMatch(selection, ranked);
            }
        }

        boolean emptyPayload = payload == null;
        boolean staleDb = !emptyPayload
                && (selection.lastUpdatedAt() == null
                || selection.lastUpdatedAt().plus(DB_STALE_THRESHOLD).isBefore(now));
        boolean stale = cached != null && cached.state() == CricketCacheService.CacheState.STALE
                || (staleDb && degraded);

        CricketDataFreshness freshness;
        if (emptyPayload && degraded) {
            freshness = CricketDataFreshness.UNAVAILABLE;
        } else if (stale) {
            freshness = CricketDataFreshness.STALE;
        } else if (cached != null && cached.state() != CricketCacheService.CacheState.MISS) {
            freshness = CricketDataFreshness.CACHED;
        } else {
            freshness = CricketDataFreshness.FRESH;
        }
        String availability = emptyPayload
                ? (degraded ? "UNAVAILABLE" : "EMPTY")
                : "AVAILABLE";

        CricketDataStatus dataStatus = CricketDataStatus.of(
                degraded,
                stale,
                unavailable,
                now,
                freshness,
                selection == null ? null : selection.lastUpdatedAt(),
                selection == null ? List.of() : selection.providers(),
                availability);

        return new CricketResponse<>(payload, dataStatus);
    }

    private FeaturedMatch toFeaturedMatch(FeaturedSelection selection, RankedFeaturedCandidate ranked) {
        CricketMatch model = selection.match();
        OffsetDateTime scheduledAtUtc = model.scheduledAt() == null
                ? null
                : model.scheduledAt().withOffsetSameInstant(ZoneOffset.UTC);
        return new FeaturedMatch(
                model.id(),
                toTeamRef(selection.candidate().homeTeamId(), model.teams(), 0),
                toTeamRef(selection.candidate().awayTeamId(), model.teams(), 1),
                model.format() == null ? null : model.format(),
                model.series(),
                selection.candidate().seriesId(),
                selection.season(),
                model.venue(),
                scheduledAtUtc,
                DISPLAY_TIMEZONE,
                DISPLAY_TIMEZONE_LABEL,
                model.status(),
                model.matchPhase(),
                ranked.lifecycle(),
                ranked.ranking());
    }

    private FeaturedTeamRef toTeamRef(String canonicalTeamId, List<TeamRef> teams, int index) {
        TeamRef ref = teams != null && teams.size() > index ? teams.get(index) : null;
        return new FeaturedTeamRef(
                canonicalTeamId,
                ref == null || ref.name() == null || ref.name().isBlank() ? canonicalTeamId : ref.name(),
                ref == null ? null : ref.shortName(),
                ref == null ? null : ref.color(),
                // Never expose provider-hosted logo URLs: licences are unverified.
                null);
    }

    private List<String> currentlyDownProviders() {
        List<String> down = new ArrayList<>(2);
        for (CricketProvider provider : CricketProvider.values()) {
            if (healthService.findHealth(provider)
                    .map(health -> "DOWN".equalsIgnoreCase(health.getStatus()))
                    .orElse(false)) {
                down.add(provider.name());
            }
        }
        return List.copyOf(down);
    }

    // ------------------------------------------------------------------
    // Cached snapshot
    // ------------------------------------------------------------------

    /**
     * Immutable selection snapshot stored in the cache. The lifecycle/timing
     * surfaces are recomputed at response time; only verified persisted data is
     * cached.
     */
    record FeaturedSelection(
            CricketMatch match,
            FeaturedCandidate candidate,
            Instant lastUpdatedAt,
            Integer season,
            List<String> providers) {

        static FeaturedSelection empty() {
            return new FeaturedSelection(null, null, null, null, List.of());
        }
    }

    private static final List<String> ACTIVE_STATUS_NAMES = List.of(
            CricketMatchStatus.LIVE.name(),
            CricketMatchStatus.INNINGS_BREAK.name(),
            CricketMatchStatus.DELAYED.name(),
            CricketMatchStatus.INTERRUPTED.name(),
            CricketMatchStatus.STUMPS.name());
}
