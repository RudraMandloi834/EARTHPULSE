package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStatisticsDto;
import com.earthpulse.api.cricket.dto.HighlightlySquadDto;
import com.earthpulse.api.cricket.dto.HighlightlySquadPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketMatchSquadEntity;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketSquad;
import com.earthpulse.api.cricket.model.CricketSquadPlayer;
import com.earthpulse.api.cricket.model.CricketSquadTeam;
import com.earthpulse.api.cricket.model.PlayerBattingPerformance;
import com.earthpulse.api.cricket.model.PlayerBowlingPerformance;
import com.earthpulse.api.cricket.model.PlayerMatchPerformance;
import com.earthpulse.api.cricket.quota.CricketQuotaExceededException;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketMatchSquadRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Match squads sourced from Highlightly.
 *
 * <p>Highlightly publishes the team squad on the match detail route
 * ({@code GET /matches/{id}}). The provider does not publish a confirmed
 * playing XI, so Earthpulse never labels a squad list as a confirmed XI and
 * states the difference in the response note.</p>
 *
 * <p>Reads are database-first: the squad is persisted once it has been fetched,
 * and public GET requests never wait for a provider call.</p>
 */
@Service
public class CricketHighlightlySquadService {

    private static final Logger log = LoggerFactory.getLogger(CricketHighlightlySquadService.class);

    /** Squads are stable for a match; the cache exists to protect the daily quota. */
    private static final Duration MATCH_DETAIL_TTL = Duration.ofHours(6);

    /** Persisted squads older than this are refreshed in the background. */
    private static final Duration SQUAD_STALE_AFTER = Duration.ofHours(12);

    /** A stored "no squad" answer is re-checked after this delay. */
    private static final Duration UNAVAILABLE_RETRY_AFTER = Duration.ofHours(6);

    /** Minimum delay between two background refresh attempts for the same match. */
    private static final Duration REFRESH_MIN_INTERVAL = Duration.ofMinutes(30);

    private static final int MAX_LOOKUP_HOURS = 36;

    private static final TypeReference<List<Map<String, Object>>> TEAM_LIST_TYPE = new TypeReference<>() { };

    private final CricketMatchRepository matchRepository;
    private final CricketMatchSquadRepository squadRepository;
    private final HighlightlyCricketClient client;
    private final CricketCacheService cacheService;
    private final CricketQuotaGuard quotaGuard;
    private final CricketProviderHealthService healthService;
    private final CricketHighlightlyPlayerService playerService;
    private final CricketPlayerIdentityService identityService;
    private final ObjectMapper objectMapper;
    private final Executor asyncExecutor;
    private final ExecutorService ownedExecutor;
    private final Clock clock;

    private final Map<String, Instant> lastRefreshAttempt = new ConcurrentHashMap<>();
    private final Map<String, Boolean> inflight = new ConcurrentHashMap<>();

    @Autowired
    public CricketHighlightlySquadService(CricketMatchRepository matchRepository,
                                          CricketMatchSquadRepository squadRepository,
                                          HighlightlyCricketClient client,
                                          CricketCacheService cacheService,
                                          CricketQuotaGuard quotaGuard,
                                          CricketProviderHealthService healthService,
                                          CricketHighlightlyPlayerService playerService,
                                          CricketPlayerIdentityService identityService,
                                          ObjectMapper objectMapper) {
        this(matchRepository, squadRepository, client, cacheService, quotaGuard, healthService,
                playerService, identityService, objectMapper, null, Clock.systemUTC());
    }

    CricketHighlightlySquadService(CricketMatchRepository matchRepository,
                                   CricketMatchSquadRepository squadRepository,
                                   HighlightlyCricketClient client,
                                   CricketCacheService cacheService,
                                   CricketQuotaGuard quotaGuard,
                                   CricketProviderHealthService healthService,
                                   CricketHighlightlyPlayerService playerService,
                                   CricketPlayerIdentityService identityService,
                                   ObjectMapper objectMapper,
                                   Executor customExecutor,
                                   Clock clock) {
        this.matchRepository = matchRepository;
        this.squadRepository = squadRepository;
        this.client = client;
        this.cacheService = cacheService;
        this.quotaGuard = quotaGuard == null ? CricketQuotaGuard.NO_OP : quotaGuard;
        this.healthService = healthService;
        this.playerService = playerService;
        this.identityService = identityService;
        this.objectMapper = objectMapper;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        if (customExecutor != null) {
            this.ownedExecutor = null;
            this.asyncExecutor = customExecutor;
        } else {
            this.ownedExecutor = createBoundedDaemonExecutor();
            this.asyncExecutor = this.ownedExecutor;
        }
    }

    private static ExecutorService createBoundedDaemonExecutor() {
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "cricket-hl-squad-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                1, 2, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(32),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdownNow();
        }
    }

    /**
     * Public read. Serves the persisted squad and schedules a background
     * refresh when the stored copy is missing or stale.
     */
    public CricketResponse<CricketSquad> getSquads(String matchId) {
        String id = matchId == null ? "" : matchId.trim();
        if (id.isEmpty()) {
            return unavailable("A match id is required to load squads.");
        }
        Optional<CricketSquad> stored = loadStoredSquad(id);
        if (stored.isPresent()) {
            CricketSquad squad = stored.get();
            boolean stale = isStale(squad);
            if (stale) {
                triggerRefresh(id);
            }
            return new CricketResponse<>(
                    squad,
                    CricketDataStatus.of(false, stale, List.of(), clock.instant(),
                            stale ? CricketDataFreshness.STALE : CricketDataFreshness.FRESH,
                            squad.updatedAt(), List.of(CricketProvider.HIGHLIGHTLY.name()),
                            squad.hasTeams()
                                    ? CricketSquad.AVAILABILITY_AVAILABLE
                                    : CricketSquad.AVAILABILITY_UNAVAILABLE));
        }
        triggerRefresh(id);
        CricketSquad pending = new CricketSquad(List.of(),
                CricketProvider.HIGHLIGHTLY.name(),
                CricketSquad.SOURCE_NONE,
                CricketSquad.AVAILABILITY_UNAVAILABLE,
                false,
                "Squad data is being fetched from Highlightly and is not available yet.",
                clock.instant());
        return new CricketResponse<>(
                pending,
                CricketDataStatus.of(false, false, List.of(), clock.instant(),
                        CricketDataFreshness.CACHED, null, List.of(CricketProvider.HIGHLIGHTLY.name()),
                        "PENDING"));
    }

    /**
     * Fetches the squad from Highlightly and persists it. Safe to call from a
     * background task; provider failures never propagate to public reads.
     */
    public Optional<CricketSquad> refreshSquads(String matchId) {
        String id = matchId == null ? "" : matchId.trim();
        if (id.isEmpty()) {
            return Optional.empty();
        }
        Optional<CricketMatchEntity> canonical = matchRepository.findById(id);
        if (canonical.isEmpty()) {
            return Optional.empty();
        }
        CricketMatchEntity match = canonical.get();
        List<String> teamNames = teamNames(match.getTeams());
        try {
            Optional<String> hlMatchId = resolveHighlightlyMatchId(match, teamNames);
            if (hlMatchId.isEmpty()) {
                CricketSquad empty = new CricketSquad(List.of(),
                        CricketProvider.HIGHLIGHTLY.name(),
                        CricketSquad.SOURCE_NONE,
                        CricketSquad.AVAILABILITY_UNAVAILABLE,
                        false,
                        "Highlightly does not publish a squad for this fixture yet.",
                        clock.instant());
                persist(id, empty);
                return Optional.of(empty);
            }
            HighlightlyMatchDto detail = fetchMatchDetail(hlMatchId.get());
            CricketSquad squad = mapSquad(detail, teamNames);
            persist(id, squad);
            return Optional.of(squad);
        } catch (CricketQuotaExceededException e) {
            log.info("Highlightly squad refresh skipped for {}: daily quota exhausted", id);
            return Optional.empty();
        } catch (RuntimeException e) {
            log.info("Highlightly squad refresh failed for {}: {}", id, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Match-specific performance of one player.
     *
     * <p>Served from the persisted squad payload, so a player-profile read
     * never calls the provider. Returns an empty optional when the provider did
     * not publish a card for that player.</p>
     */
    public Optional<PlayerMatchPerformance> matchPerformance(String matchId, String playerName) {
        String id = matchId == null ? "" : matchId.trim();
        if (id.isEmpty() || playerName == null || playerName.isBlank()) {
            return Optional.empty();
        }
        Optional<CricketSquad> stored = loadStoredSquad(id);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        PlayerMatchPerformance performance = stored.get().performanceFor(playerName);
        if (performance == null) {
            return Optional.empty();
        }
        return Optional.of(new PlayerMatchPerformance(id, performance.team(), performance.playerName(),
                performance.batting(), performance.bowling(), performance.source()));
    }

    /**
     * Extracts the provider's match-specific batting and bowling cards.
     *
     * <p>Keyed by the lower-cased player name so the persisted payload can be
     * looked up without another provider call. The provider publishes team
     * fielding totals only, so no per-player fielding card exists.</p>
     */
    private Map<String, PlayerMatchPerformance> extractPerformances(HighlightlyMatchDto detail) {
        Map<String, PlayerMatchPerformance> performances = new LinkedHashMap<>();
        if (detail == null || detail.statistics() == null) {
            return performances;
        }
        for (HighlightlyMatchStatisticsDto innings : detail.statistics()) {
            if (innings == null) {
                continue;
            }
            String team = innings.name() != null && !innings.name().isBlank() ? innings.name() : null;
            if (innings.inningBatsmen() != null) {
                for (var batsman : innings.inningBatsmen()) {
                    if (batsman == null || batsman.player() == null || batsman.player().name() == null) {
                        continue;
                    }
                    String key = performanceKey(batsman.player().name());
                    if (key.isEmpty()) {
                        continue;
                    }
                    PlayerMatchPerformance existing = performances.get(key);
                    PlayerBattingPerformance batting = new PlayerBattingPerformance(
                            batsman.runs(), batsman.balls(), batsman.fours(), batsman.sixes(),
                            batsman.battingStrikeRate(), batsman.dismissalStatus());
                    performances.put(key, new PlayerMatchPerformance(
                            null, team, batsman.player().name().trim(),
                            batting, existing == null ? null : existing.bowling(),
                            CricketProvider.HIGHLIGHTLY.name()));
                }
            }
            if (innings.inningBowlers() != null) {
                for (var bowler : innings.inningBowlers()) {
                    if (bowler == null || bowler.player() == null || bowler.player().name() == null) {
                        continue;
                    }
                    String key = performanceKey(bowler.player().name());
                    if (key.isEmpty()) {
                        continue;
                    }
                    PlayerMatchPerformance existing = performances.get(key);
                    PlayerBowlingPerformance bowling = new PlayerBowlingPerformance(
                            bowler.overs(), bowler.maidens(), bowler.wickets(),
                            bowler.concededRuns(), bowler.economy());
                    performances.put(key, new PlayerMatchPerformance(
                            null, team, bowler.player().name().trim(),
                            existing == null ? null : existing.batting(), bowling,
                            CricketProvider.HIGHLIGHTLY.name()));
                }
            }
        }
        return performances;
    }

    /** Lookup key for a persisted match figure. */
    private static String performanceKey(String name) {
        if (name == null) {
            return "";
        }
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private HighlightlyMatchDto fetchMatchDetail(String hlMatchId) {
        String cacheKey = "hl:match:detail:" + hlMatchId;
        return cacheService.get(cacheKey, MATCH_DETAIL_TTL, () -> {
            quotaGuard.acquire(CricketProvider.HIGHLIGHTLY, false, "match_squad");
            try {
                HighlightlyMatchDto detail = client.fetchMatch(hlMatchId);
                quotaGuard.recordSuccess(CricketProvider.HIGHLIGHTLY);
                healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
                return detail;
            } catch (CricketProviderException e) {
                quotaGuard.recordFailure(CricketProvider.HIGHLIGHTLY, e.getHttpStatus() == 429);
                if (e.getHttpStatus() != 404) {
                    healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                }
                throw e;
            } catch (RuntimeException e) {
                quotaGuard.recordFailure(CricketProvider.HIGHLIGHTLY, false);
                healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                throw e;
            }
        });
    }

    /**
     * Finds the Highlightly match that corresponds to a canonical match.
     *
     * <p>Preference order: the canonical row is already a Highlightly row, then
     * an already persisted Highlightly fixture with the same teams on the same
     * day, then the provider match list for that day.</p>
     */
    private Optional<String> resolveHighlightlyMatchId(CricketMatchEntity match, List<String> teamNames) {
        if (CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(match.getProvider())
                && match.getProviderId() != null && !match.getProviderId().isBlank()) {
            return Optional.of(match.getProviderId());
        }
        OffsetDateTime scheduledAt = match.getScheduledAt();
        if (scheduledAt != null && !teamNames.isEmpty()) {
            OffsetDateTime start = scheduledAt.minusHours(MAX_LOOKUP_HOURS);
            OffsetDateTime end = scheduledAt.plusHours(MAX_LOOKUP_HOURS);
            List<CricketMatchEntity> candidates = matchRepository
                    .findByProviderAndScheduledAtBetweenOrderByScheduledAtAsc(
                            CricketProvider.HIGHLIGHTLY.name(), start, end);
            for (CricketMatchEntity candidate : candidates) {
                if (candidate.getProviderId() == null || candidate.getProviderId().isBlank()) {
                    continue;
                }
                if (sameTeams(teamNames(candidate.getTeams()), teamNames)) {
                    return Optional.of(candidate.getProviderId());
                }
            }
        }
        if (scheduledAt == null || teamNames.isEmpty()) {
            return Optional.empty();
        }
        String date = scheduledAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().toString();
        List<HighlightlyMatchDto> matches = fetchMatchesForDate(date);
        for (HighlightlyMatchDto candidate : matches) {
            List<String> candidateTeams = new ArrayList<>();
            if (candidate.homeTeam() != null && candidate.homeTeam().name() != null) {
                candidateTeams.add(candidate.homeTeam().name());
            }
            if (candidate.awayTeam() != null && candidate.awayTeam().name() != null) {
                candidateTeams.add(candidate.awayTeam().name());
            }
            if (sameTeams(candidateTeams, teamNames)) {
                return Optional.of(candidate.id());
            }
        }
        return Optional.empty();
    }

    private List<HighlightlyMatchDto> fetchMatchesForDate(String date) {
        String cacheKey = "hl:matches:date:" + date;
        return cacheService.get(cacheKey, MATCH_DETAIL_TTL, () -> {
            quotaGuard.acquire(CricketProvider.HIGHLIGHTLY, false, "match_squad_lookup");
            try {
                List<HighlightlyMatchDto> matches = client.fetchMatches(date, 100, 0);
                quotaGuard.recordSuccess(CricketProvider.HIGHLIGHTLY);
                healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
                return matches;
            } catch (CricketProviderException e) {
                quotaGuard.recordFailure(CricketProvider.HIGHLIGHTLY, e.getHttpStatus() == 429);
                throw e;
            } catch (RuntimeException e) {
                quotaGuard.recordFailure(CricketProvider.HIGHLIGHTLY, false);
                throw e;
            }
        });
    }

    /**
     * Maps the provider squad onto Earthpulse squads. The provider squad is
     * labelled as a match squad and never as a confirmed playing XI.
     */
    private CricketSquad mapSquad(HighlightlyMatchDto detail, List<String> canonicalTeams) {
        List<CricketSquadTeam> teams = new ArrayList<>();
        Map<String, PlayerMatchPerformance> performances = extractPerformances(detail);
        if (detail != null && detail.squad() != null) {
            for (HighlightlySquadDto squad : detail.squad()) {
                if (squad == null) {
                    continue;
                }
                HighlightlyTeamDto team = squad.team();
                String teamName = team == null ? null : team.name();
                List<CricketSquadPlayer> players = new ArrayList<>();
                if (squad.players() != null) {
                    for (HighlightlySquadPlayerDto player : squad.players()) {
                        if (player == null || player.name() == null || player.name().isBlank()) {
                            continue;
                        }
                        players.add(mapPlayer(player, teamName));
                    }
                }
                if (teamName == null || teamName.isBlank()) {
                    teamName = canonicalTeams.isEmpty() ? null : canonicalTeams.get(0);
                }
                teams.add(new CricketSquadTeam(
                        teamName,
                        team == null ? null : team.abbreviation(),
                        team == null ? null : team.logo(),
                        team == null ? null : team.id(),
                        players,
                        CricketSquad.SOURCE_MATCH_SQUAD));
            }
        }
        if (teams.isEmpty()) {
            return new CricketSquad(List.of(),
                    CricketProvider.HIGHLIGHTLY.name(),
                    CricketSquad.SOURCE_NONE,
                    CricketSquad.AVAILABILITY_UNAVAILABLE,
                    false,
                    "Highlightly does not publish a squad for this fixture yet.",
                    clock.instant(),
                    performances.isEmpty() ? null : performances);
        }
        return new CricketSquad(teams,
                CricketProvider.HIGHLIGHTLY.name(),
                CricketSquad.SOURCE_MATCH_SQUAD,
                CricketSquad.AVAILABILITY_AVAILABLE,
                false,
                "Match squad published by Highlightly. The provider does not split the list into a confirmed playing XI and a bench.",
                clock.instant(),
                performances.isEmpty() ? null : performances);
    }

    private CricketSquadPlayer mapPlayer(HighlightlySquadPlayerDto player, String teamName) {
        List<String> roles = player.roles() == null ? List.of() : player.roles();
        Boolean captain = null;
        Boolean wicketkeeper = null;
        for (String role : roles) {
            if (role == null) {
                continue;
            }
            String normalized = role.trim().toLowerCase(Locale.ROOT);
            if (normalized.contains("captain")) {
                captain = Boolean.TRUE;
            }
            if (normalized.contains("wicketkeeper") || normalized.contains("wicket-keeper")
                    || normalized.contains("keeper")) {
                wicketkeeper = Boolean.TRUE;
            }
        }
        Optional<String> canonicalId = identityService.findCanonicalIdByName(player.name(), teamName);
        String providerPlayerId = canonicalId
                .flatMap(id -> identityService.findProviderPlayerId(CricketProvider.HIGHLIGHTLY, id))
                .orElse(null);
        return new CricketSquadPlayer(
                player.name().trim(),
                canonicalId.orElse(null),
                providerPlayerId,
                roles,
                player.battingStyles() == null ? List.of() : player.battingStyles(),
                player.bowlingStyles() == null ? List.of() : player.bowlingStyles(),
                captain,
                wicketkeeper,
                null,
                false);
    }

    private void persist(String matchId, CricketSquad squad) {
        if (squad == null) {
            return;
        }
        try {
            CricketMatchSquadEntity entity = squadRepository
                    .findByMatchIdAndProviderAndSource(matchId, CricketProvider.HIGHLIGHTLY.name(),
                            squad.source())
                    .orElseGet(() -> {
                        CricketMatchSquadEntity created = new CricketMatchSquadEntity();
                        created.setMatchId(matchId);
                        created.setProvider(CricketProvider.HIGHLIGHTLY.name());
                        created.setSource(squad.source());
                        return created;
                    });
            entity.setPayload(objectMapper.writeValueAsString(squad));
            entity.setUpdatedAt(Instant.now());
            squadRepository.save(entity);
        } catch (Exception e) {
            log.info("Cricket squad could not be persisted for {}: {}", matchId, e.getMessage());
        }
    }

    private Optional<CricketSquad> loadStoredSquad(String matchId) {
        try {
            List<CricketMatchSquadEntity> rows = squadRepository.findByMatchId(matchId);
            for (CricketMatchSquadEntity row : rows) {
                if (!CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(row.getProvider())) {
                    continue;
                }
                if (CricketSquad.SOURCE_NONE.equals(row.getSource())) {
                    if (row.getUpdatedAt() != null
                            && row.getUpdatedAt().plus(UNAVAILABLE_RETRY_AFTER).isAfter(clock.instant())) {
                        return Optional.of(readSquad(row));
                    }
                    continue;
                }
                return Optional.of(readSquad(row));
            }
        } catch (Exception e) {
            log.info("Cricket squad could not be read for {}: {}", matchId, e.getMessage());
        }
        return Optional.empty();
    }

    private CricketSquad readSquad(CricketMatchSquadEntity row) {
        try {
            CricketSquad squad = objectMapper.readValue(row.getPayload(), CricketSquad.class);
            if (squad.updatedAt() == null) {
                return new CricketSquad(squad.teams(), squad.provider(), squad.source(),
                        squad.availability(), squad.confirmedPlayingXi(), squad.note(), row.getUpdatedAt());
            }
            return squad;
        } catch (Exception e) {
            return new CricketSquad(List.of(), row.getProvider(), CricketSquad.SOURCE_NONE,
                    CricketSquad.AVAILABILITY_UNAVAILABLE, false,
                    "Stored squad could not be read.", row.getUpdatedAt());
        }
    }

    private boolean isStale(CricketSquad squad) {
        if (squad == null || squad.updatedAt() == null) {
            return true;
        }
        if (CricketSquad.SOURCE_NONE.equals(squad.source())) {
            return squad.updatedAt().plus(UNAVAILABLE_RETRY_AFTER).isBefore(clock.instant());
        }
        return squad.updatedAt().plus(SQUAD_STALE_AFTER).isBefore(clock.instant());
    }

    private void triggerRefresh(String matchId) {
        Instant now = clock.instant();
        Instant last = lastRefreshAttempt.get(matchId);
        if (last != null && last.plus(REFRESH_MIN_INTERVAL).isAfter(now)) {
            return;
        }
        if (inflight.putIfAbsent(matchId, Boolean.TRUE) != null) {
            return;
        }
        lastRefreshAttempt.put(matchId, now);
        try {
            asyncExecutor.execute(() -> {
                try {
                    refreshSquads(matchId);
                } catch (RuntimeException e) {
                    log.debug("Background cricket squad refresh skipped for {}: {}", matchId, e.getMessage());
                } finally {
                    inflight.remove(matchId);
                }
            });
        } catch (RuntimeException e) {
            inflight.remove(matchId);
            lastRefreshAttempt.remove(matchId, now);
        }
    }

    private CricketResponse<CricketSquad> unavailable(String note) {
        CricketSquad squad = new CricketSquad(List.of(),
                CricketProvider.HIGHLIGHTLY.name(),
                CricketSquad.SOURCE_NONE,
                CricketSquad.AVAILABILITY_UNAVAILABLE,
                false,
                note,
                clock.instant());
        return new CricketResponse<>(
                squad,
                CricketDataStatus.of(false, false, List.of(), clock.instant(),
                        CricketDataFreshness.UNAVAILABLE, null, List.of(CricketProvider.HIGHLIGHTLY.name()),
                        CricketSquad.AVAILABILITY_UNAVAILABLE));
    }

    /** Team names stored on a canonical match row. */
    List<String> teamNames(String teamsJson) {
        if (teamsJson == null || teamsJson.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(teamsJson, TEAM_LIST_TYPE);
            List<String> names = new ArrayList<>();
            if (parsed != null) {
                for (Map<String, Object> team : parsed) {
                    Object name = team.get("name");
                    if (name instanceof String text && !text.isBlank()) {
                        names.add(text.trim());
                    }
                }
            }
            return names;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** True when both team lists contain the same two teams, in any order. */
    static boolean sameTeams(List<String> left, List<String> right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) {
            return false;
        }
        List<String> a = new ArrayList<>();
        List<String> b = new ArrayList<>();
        for (String value : left) {
            a.add(CricketPlayerNameNormalizer.normalize(value));
        }
        for (String value : right) {
            b.add(CricketPlayerNameNormalizer.normalize(value));
        }
        if (a.size() != b.size()) {
            return false;
        }
        return a.containsAll(b) && b.containsAll(a);
    }
}
