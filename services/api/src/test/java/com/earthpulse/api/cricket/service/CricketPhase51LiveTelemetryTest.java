package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsStateDto;
import com.earthpulse.api.cricket.dto.BigBallsStateMetaDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStatesDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScoreState;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.service.CricketDataService.LiveStateRefreshResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Phase 5.1 regression coverage for live telemetry correctness, provider
 * timestamp handling, stale/partial payload protection, bounded Big Balls
 * /state scheduling, quota safety, and read-path freshness/consistency.
 */
class CricketPhase51LiveTelemetryTest {

    private CricketProviderRegistry registry;
    private CricketProviderMappingService mappingService;
    private CricketConflictService conflictService;
    private CricketProviderHealthService healthService;
    private CricketCacheService cacheService;
    private CricketMatchRepository matchRepository;
    private CricketLiveStateRepository liveStateRepository;
    private CricketQuotaGuard quotaGuard;
    private BigBallsCricketClient bigBallsClient;
    private HighlightlyCricketClient highlightlyClient;
    private CricketMatchRefreshService service;

    private final Map<String, CricketMatchEntity> matches = new LinkedHashMap<>();
    private final Map<CricketLiveStateEntity.PK, CricketLiveStateEntity> liveStates = new LinkedHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @BeforeEach
    void setUp() {
        matches.clear();
        liveStates.clear();
        registry = mock(CricketProviderRegistry.class);
        mappingService = mock(CricketProviderMappingService.class);
        conflictService = mock(CricketConflictService.class);
        healthService = mock(CricketProviderHealthService.class);
        cacheService = mock(CricketCacheService.class);
        matchRepository = mock(CricketMatchRepository.class);
        liveStateRepository = mock(CricketLiveStateRepository.class);
        quotaGuard = mock(CricketQuotaGuard.class);
        bigBallsClient = mock(BigBallsCricketClient.class);
        highlightlyClient = mock(HighlightlyCricketClient.class);

        when(registry.bigBalls()).thenReturn(bigBallsClient);
        when(registry.highlightly()).thenReturn(highlightlyClient);
        when(mappingService.findProviderId(any(), anyString())).thenReturn(Optional.empty());

        when(cacheService.get(anyString(), any(Duration.class), any())).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(2)).get());

        when(matchRepository.findById(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(matches.get(invocation.getArgument(0))));
        when(matchRepository.save(any(CricketMatchEntity.class))).thenAnswer(invocation -> {
            CricketMatchEntity entity = invocation.getArgument(0);
            matches.put(entity.getId(), entity);
            return entity;
        });
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyCollection())).thenAnswer(invocation -> {
            Collection<?> statuses = invocation.getArgument(0);
            return matches.values().stream()
                    .filter(entity -> statuses.contains(entity.getStatus()))
                    .toList();
        });

        when(liveStateRepository.findById(any(CricketLiveStateEntity.PK.class))).thenAnswer(invocation ->
                Optional.ofNullable(liveStates.get(invocation.getArgument(0))));
        when(liveStateRepository.save(any(CricketLiveStateEntity.class))).thenAnswer(invocation -> {
            CricketLiveStateEntity state = invocation.getArgument(0);
            liveStates.put(new CricketLiveStateEntity.PK(state.getMatchId(), state.getInningsId()), state);
            return state;
        });
        when(liveStateRepository.findByMatchIdOrderByInningsIdAsc(anyString())).thenAnswer(invocation -> {
            String matchId = invocation.getArgument(0);
            return liveStates.values().stream()
                    .filter(state -> matchId.equals(state.getMatchId()))
                    .sorted(Comparator.comparing(CricketLiveStateEntity::getInningsId))
                    .toList();
        });

        when(quotaGuard.hasNormalBudget(any())).thenReturn(true);

        service = new CricketMatchRefreshService(
                registry,
                mappingService,
                conflictService,
                healthService,
                cacheService,
                matchRepository,
                liveStateRepository,
                mock(CricketScorecardRepository.class),
                mock(CricketSeriesRepository.class),
                mock(CricketStandingRepository.class),
                mock(CricketPlayerRepository.class),
                objectMapper,
                quotaGuard,
                CricketChangePublisher.NO_OP,
                CricketTeamIdentityService.inMemoryFallback(),
                mock(CricketSeriesProviderMappingRepository.class),
                Runnable::run,
                Clock.systemUTC());
    }

    @Test
    @DisplayName("Highlightly score without a slash persists NULL wickets instead of fabricating 0")
    void highlightlyMissingWicketsPersistsNull() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, "m-hl")).thenReturn(Optional.of("hl-1"));
        when(highlightlyClient.fetchMatch("hl-1")).thenReturn(highlightlyMatch(
                "hl-1", "In Play",
                new HighlightlyTeamStateDto("142", "16.4 ov"),
                null));

        CricketMatchEntity entity = saveMatch("m-hl", "HIGHLIGHTLY", "hl-1", "HIGHLIGHTLY",
                "LIVE", "LIVE", null);
        CricketMatchDetail detail = service.refreshMatchDetail("m-hl").value();

        CricketLiveStateEntity state = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "home"));
        assertThat(state).isNotNull();
        assertThat(state.getRuns()).isEqualTo(142);
        assertThat(state.getWickets()).isNull();
        assertThat(state.getOvers()).isEqualTo("16.4");
        assertThat(state.getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(state.getProviderRecordedAt()).isNull();
        assertThat(state.getFetchedAt()).isNotNull();
        assertThat(detail.liveState()).hasSize(1);
        assertThat(detail.liveState().get(0).runs()).isEqualTo(142);
        assertThat(detail.liveState().get(0).wickets()).isNull();
        assertThat(detail.match().score().wickets()).isNull();
    }

    @Test
    @DisplayName("Incomplete Highlightly state preserves previously known wickets, overs and target")
    void highlightlyPartialStateDoesNotEraseKnownTelemetry() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, "m-hl2")).thenReturn(Optional.of("hl-2"));
        when(highlightlyClient.fetchMatch("hl-2")).thenReturn(highlightlyMatch(
                "hl-2", "In Play",
                new HighlightlyTeamStateDto("150", "17.4 ov"),
                null));

        CricketMatchEntity entity = saveMatch("m-hl2", "HIGHLIGHTLY", "hl-2", "HIGHLIGHTLY",
                "LIVE", "LIVE", scoreJson("17.2", 150, 3, null, null, null));
        saveLiveState(entity.getId(), "home", 150, 3, "17.2", null, 181, null,
                "HIGHLIGHTLY", null, Instant.now().minusSeconds(60), "LIVE", "LIVE");

        service.refreshMatchDetail("m-hl2");

        CricketLiveStateEntity state = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "home"));
        assertThat(state.getRuns()).isEqualTo(150);
        assertThat(state.getWickets()).isEqualTo(3);
        assertThat(state.getOvers()).isEqualTo("17.4");
        assertThat(state.getTarget()).isEqualTo(181);
    }

    @Test
    @DisplayName("Out-of-order Highlightly snapshot with older/clock-skewed fetched_at never overwrites newer state")
    void highlightlyOutOfOrderSnapshotIsRejected() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, "m-hl3")).thenReturn(Optional.of("hl-3"));
        when(highlightlyClient.fetchMatch("hl-3")).thenReturn(highlightlyMatch(
                "hl-3", "In Play",
                new HighlightlyTeamStateDto("90/1", "10.0 ov"),
                null));

        CricketMatchEntity entity = saveMatch("m-hl3", "HIGHLIGHTLY", "hl-3", "HIGHLIGHTLY",
                "LIVE", "LIVE", scoreJson("18.0", 170, 4, null, null, null));
        Instant futureFetch = Instant.now().plusSeconds(300);
        saveLiveState(entity.getId(), "home", 170, 4, "18.0", null, null, null,
                "HIGHLIGHTLY", null, futureFetch, "LIVE", "LIVE");

        service.refreshMatchDetail("m-hl3");

        CricketLiveStateEntity state = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "home"));
        assertThat(state.getRuns()).isEqualTo(170);
        assertThat(state.getWickets()).isEqualTo(4);
        assertThat(state.getFetchedAt()).isEqualTo(futureFetch);
    }

    @Test
    @DisplayName("Stale non-terminal Highlightly payload never reverts a terminal match or rewrites its score")
    void staleHighlightlyPayloadCannotRevertTerminalMatch() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, "m-term")).thenReturn(Optional.of("hl-term"));
        when(highlightlyClient.fetchMatch("hl-term")).thenReturn(highlightlyMatch(
                "hl-term", "In Play",
                new HighlightlyTeamStateDto("150/2", "20.0 ov"),
                new HighlightlyTeamStateDto("120/3", "20.0 ov")));

        CricketMatchEntity entity = saveMatch("m-term", "HIGHLIGHTLY", "hl-term", "HIGHLIGHTLY",
                "COMPLETED", "COMPLETED",
                scoreJson(null, 188, 4, "India U19 won by 99 runs", 188, 89));

        service.refreshMatchDetail("m-term");

        assertThat(entity.getStatus()).isEqualTo("COMPLETED");
        assertThat(entity.getMatchPhase()).isEqualTo("COMPLETED");
        CricketScore stored = parseScore(entity);
        assertThat(stored.total()).isEqualTo(188);
        assertThat(stored.wickets()).isEqualTo(4);
        assertThat(stored.homeScore()).isEqualTo(188);
        assertThat(stored.awayScore()).isEqualTo(89);
        assertThat(stored.result()).isEqualTo("India U19 won by 99 runs");
        assertThat(liveStates).isEmpty();
    }

    @Test
    @DisplayName("Terminal match incomplete payload fills only unknown fields without lowering known totals")
    void terminalMatchIncompletePayloadOnlyFillsMissingFields() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, "m-term2")).thenReturn(Optional.of("hl-term2"));
        when(highlightlyClient.fetchMatch("hl-term2")).thenReturn(highlightlyMatch(
                "hl-term2", "Completed",
                new HighlightlyTeamStateDto("150/2", "42.5 ov"),
                new HighlightlyTeamStateDto("89/10", "30.0 ov")));

        CricketMatchEntity entity = saveMatch("m-term2", "HIGHLIGHTLY", "hl-term2", "HIGHLIGHTLY",
                "COMPLETED", "COMPLETED",
                scoreJson(null, 188, 4, "India U19 won by 99 runs", 188, 89));

        service.refreshMatchDetail("m-term2");

        CricketScore stored = parseScore(entity);
        assertThat(stored.total()).isEqualTo(188);
        assertThat(stored.wickets()).isEqualTo(4);
        assertThat(stored.homeScore()).isEqualTo(188);
        assertThat(stored.awayScore()).isEqualTo(89);
        assertThat(stored.overs()).isEqualTo("42.5");
        assertThat(entity.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Big Balls /state persists overs, wickets, RR, target, required RR and provider recorded_at")
    void bigBallsStatePersistsFullTelemetryAndProviderTimestamp() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatch("bb-1")).thenReturn(bigBallsMatch("bb-1", "live", 120, 90));
        when(bigBallsClient.fetchState("bb-1")).thenReturn(bigBallsState(
                "bb-1", 2, "16.4", 142, 3, "8.52", 181, "7.50", null, null,
                "2026-12-17T08:00:00Z", "live"));

        CricketMatchEntity entity = saveMatch("m-bb", "BIGBALLS", "bb-1", "BIGBALLS",
                "LIVE", "LIVE", scoreJson(null, 120, null, null, 120, 90));

        service.refreshMatchDetail("m-bb");

        CricketLiveStateEntity state = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "2"));
        assertThat(state).isNotNull();
        assertThat(state.getRuns()).isEqualTo(142);
        assertThat(state.getWickets()).isEqualTo(3);
        assertThat(state.getOvers()).isEqualTo("16.4");
        assertThat(state.getRunRate()).isEqualTo("8.52");
        assertThat(state.getTarget()).isEqualTo(181);
        assertThat(state.getRequiredRunRate()).isEqualTo("7.5");
        assertThat(state.getProvider()).isEqualTo("BIGBALLS");
        assertThat(state.getProviderRecordedAt()).isEqualTo(Instant.parse("2026-12-17T08:00:00Z"));
        assertThat(state.getFetchedAt()).isNotNull();
        assertThat(parseScore(entity).total()).isEqualTo(142);
    }

    @Test
    @DisplayName("Big Balls missing wickets stay NULL and incomplete same-provider payloads preserve known values")
    void bigBallsMissingWicketsAndPartialPayloadsRemainHonest() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatch("bb-2")).thenReturn(bigBallsMatch("bb-2", "live", 100, 80));
        when(bigBallsClient.fetchState("bb-2")).thenReturn(
                bigBallsState("bb-2", 1, "10.0", 100, null, null, null, null, null, null,
                        "2026-12-17T08:00:00Z", "live"),
                bigBallsState("bb-2", 1, "11.0", 110, null, "10.0", null, null, null, null,
                        "2026-12-17T08:05:00Z", "live"),
                bigBallsState("bb-2", 1, null, null, 2, null, 181, "6.5", null, null,
                        "2026-12-17T08:10:00Z", "live"));

        CricketMatchEntity entity = saveMatch("m-bb2", "BIGBALLS", "bb-2", "BIGBALLS",
                "LIVE", "LIVE", scoreJson(null, 100, null, null, 100, 80));

        service.refreshMatchDetail("m-bb2");
        CricketLiveStateEntity first = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "1"));
        assertThat(first.getRuns()).isEqualTo(100);
        assertThat(first.getWickets()).isNull();

        service.refreshMatchDetail("m-bb2");
        CricketLiveStateEntity second = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "1"));
        assertThat(second.getRuns()).isEqualTo(110);
        assertThat(second.getWickets()).isNull();
        assertThat(second.getOvers()).isEqualTo("11");

        service.refreshMatchDetail("m-bb2");
        CricketLiveStateEntity third = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "1"));
        assertThat(third.getRuns()).isEqualTo(110);
        assertThat(third.getWickets()).isEqualTo(2);
        assertThat(third.getOvers()).isEqualTo("11");
        assertThat(third.getTarget()).isEqualTo(181);
        assertThat(third.getRequiredRunRate()).isEqualTo("6.5");
        assertThat(parseScore(entity).total()).isEqualTo(110);
    }

    @Test
    @DisplayName("Older or untimestamped Big Balls /state snapshots cannot overwrite newer provider data")
    void bigBallsStaleOrUntimestampedStateRejected() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        Instant recordedAt = Instant.now().minusSeconds(120);
        when(bigBallsClient.fetchState("bb-3")).thenReturn(
                bigBallsState("bb-3", 1, "12.0", 90, 1, null, null, null, null, null,
                        recordedAt.minusSeconds(60).toString(), "live"),
                bigBallsState("bb-3", 1, "9.0", 60, 0, null, null, null, null, null,
                        null, "live"));

        CricketMatchEntity entity = saveMatch("m-bb3", "BIGBALLS", "bb-3", "BIGBALLS",
                "LIVE", "LIVE", scoreJson("18.0", 160, 4, null, 160, 120));
        saveLiveState(entity.getId(), "1", 160, 4, "18.0", null, null, null,
                "BIGBALLS", recordedAt, Instant.now().minus(Duration.ofMinutes(10)), "LIVE", "LIVE");

        LiveStateRefreshResult first = service.refreshActiveLiveStates(10);
        assertThat(first.providerRequests()).isEqualTo(1);
        CricketLiveStateEntity afterOlder = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "1"));
        assertThat(afterOlder.getRuns()).isEqualTo(160);
        assertThat(afterOlder.getWickets()).isEqualTo(4);
        assertThat(afterOlder.getProviderRecordedAt()).isEqualTo(recordedAt);
        assertThat(parseScore(entity).total()).isEqualTo(160);

        LiveStateRefreshResult second = service.refreshActiveLiveStates(10);
        assertThat(second.providerRequests()).isEqualTo(1);
        CricketLiveStateEntity afterUntimestamped = liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "1"));
        assertThat(afterUntimestamped.getRuns()).isEqualTo(160);
        assertThat(afterUntimestamped.getWickets()).isEqualTo(4);
        assertThat(afterUntimestamped.getProviderRecordedAt()).isEqualTo(recordedAt);
        assertThat(parseScore(entity).total()).isEqualTo(160);
    }

    @Test
    @DisplayName("Scheduler /state polling is bounded, skips fresh state and uses normal non-priority quota")
    void refreshActiveLiveStatesIsBoundedFreshAwareAndUsesNormalBudget() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchState("bb-fresh-needed")).thenReturn(bigBallsState(
                "bb-fresh-needed", 1, "5.2", 45, 1, "8.44", null, null, null, null,
                "2026-12-17T09:00:00Z", "live"));

        CricketMatchEntity due = saveMatch("m-due", "BIGBALLS", "bb-fresh-needed", "BIGBALLS",
                "LIVE", "LIVE", scoreJson(null, 45, null, null, 45, 20));
        CricketMatchEntity fresh = saveMatch("m-fresh", "BIGBALLS", "bb-fresh", "BIGBALLS",
                "LIVE", "LIVE", scoreJson("5.0", 40, 1, null, 40, 20));
        saveLiveState(fresh.getId(), "1", 40, 1, "5.0", null, null, null,
                "BIGBALLS", null, Instant.now().minusSeconds(60), "LIVE", "LIVE");
        CricketMatchEntity noBigBalls = saveMatch("m-hl-only", "HIGHLIGHTLY", "hl-only", "HIGHLIGHTLY",
                "LIVE", "LIVE", scoreJson("4.0", 30, 0, null, 30, 10));

        LiveStateRefreshResult result = service.refreshActiveLiveStates(10);

        assertThat(result.providerRequests()).isEqualTo(1);
        assertThat(result.matchesUpdated()).isEqualTo(1);
        verify(bigBallsClient, times(1)).fetchState("bb-fresh-needed");
        verify(bigBallsClient, never()).fetchState("bb-fresh");
        verify(bigBallsClient, never()).fetchState("hl-only");
        verify(quotaGuard).acquire(eq(CricketProvider.BIGBALLS), eq(false), eq("live_state"));
        verify(quotaGuard, never()).acquire(eq(CricketProvider.BIGBALLS), eq(true), anyString());
        assertThat(liveStates.get(new CricketLiveStateEntity.PK(due.getId(), "1")).getWickets()).isEqualTo(1);
        assertThat(liveStates.get(new CricketLiveStateEntity.PK(noBigBalls.getId(), "1"))).isNull();
    }

    @Test
    @DisplayName("Scheduler /state polling stops at per-run limit, respects exhausted normal budget and breaks on 429")
    void refreshActiveLiveStatesRespectsLimitBudgetAndRateLimit() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        for (int i = 1; i <= 3; i++) {
            saveMatch("m-lim-" + i, "BIGBALLS", "bb-lim-" + i, "BIGBALLS",
                    "LIVE", "LIVE", null);
            when(bigBallsClient.fetchState("bb-lim-" + i)).thenReturn(bigBallsState(
                    "bb-lim-" + i, 1, "1.0", i, 0, null, null, null, null, null,
                    "2026-12-17T09:00:00Z", "live"));
        }

        LiveStateRefreshResult limited = service.refreshActiveLiveStates(2);
        assertThat(limited.providerRequests()).isEqualTo(2);
        verify(bigBallsClient, times(2)).fetchState(anyString());

        when(quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)).thenReturn(false);
        LiveStateRefreshResult exhausted = service.refreshActiveLiveStates(10);
        assertThat(exhausted.providerRequests()).isZero();
        verify(bigBallsClient, times(2)).fetchState(anyString());

        when(quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)).thenReturn(true);
        liveStates.clear();
        when(bigBallsClient.fetchState("bb-lim-1"))
                .thenThrow(new CricketProviderException("rate limited", "BIGBALLS", "/state", 429));
        LiveStateRefreshResult rateLimited = service.refreshActiveLiveStates(10);
        assertThat(rateLimited.rateLimited()).isTrue();
        assertThat(rateLimited.unavailableProviders()).contains("BIGBALLS");
        verify(healthService).markFailure(eq(CricketProvider.BIGBALLS), anyString());
    }

    @Test
    @DisplayName("Scheduler /state polling does nothing when Big Balls is not configured")
    void refreshActiveLiveStatesSkipsWhenBigBallsNotConfigured() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(false);

        LiveStateRefreshResult result = service.refreshActiveLiveStates(10);

        assertThat(result.providerRequests()).isZero();
        assertThat(result.unavailableProviders()).contains("BIGBALLS");
        verifyNoInteractions(bigBallsClient);
    }

    @Test
    @DisplayName("Cross-provider live state selection keeps Big Balls authoritative and never presents secondary rows as canonical")
    void selectConsistentLiveStateFiltersCrossProviderRows() {
        CricketScoreState bigBalls = scoreState("1", 142, 3, CricketProvider.BIGBALLS);
        CricketScoreState highlightly = scoreState("1", 140, 2, CricketProvider.HIGHLIGHTLY);

        assertThat(CricketModelMapper.selectConsistentLiveState(
                List.of(highlightly, bigBalls), CricketProvider.HIGHLIGHTLY))
                .containsExactly(bigBalls);
        assertThat(CricketModelMapper.selectConsistentLiveState(
                List.of(highlightly), CricketProvider.BIGBALLS)).isEmpty();
        assertThat(CricketModelMapper.selectConsistentLiveState(
                List.of(highlightly), CricketProvider.HIGHLIGHTLY))
                .containsExactly(highlightly);
    }

    @Test
    @DisplayName("Detail freshness uses live-state fetched_at/provider_recorded_at over maintenance updated_at and flags stale without provider DOWN")
    void detailFreshnessUsesFetchedTimestampAndFlagsStaleWithoutDegradedProvider() {
        CricketMatchEntity entity = saveMatch("m-read", "BIGBALLS", "bb-read", "BIGBALLS",
                "LIVE", "LIVE", scoreJson("18.0", 160, 4, null, 160, 120));
        Instant oldFetch = Instant.now().minus(Duration.ofHours(2));
        entity.setUpdatedAt(Instant.now());
        saveLiveState(entity.getId(), "1", 160, 4, "18.0", null, null, null,
                "BIGBALLS", oldFetch.minusSeconds(10), oldFetch, "LIVE", "LIVE");
        liveStates.get(new CricketLiveStateEntity.PK(entity.getId(), "1")).setUpdatedAt(Instant.now());
        saveLiveState(entity.getId(), "2", 120, 6, "20.0", null, null, null,
                "HIGHLIGHTLY", null, Instant.now(), "LIVE", "LIVE");

        CricketMatchRepository readMatchRepo = mock(CricketMatchRepository.class);
        CricketLiveStateRepository readLiveRepo = mock(CricketLiveStateRepository.class);
        List<CricketLiveStateEntity> storedStates =
                liveStateRepository.findByMatchIdOrderByInningsIdAsc("m-read");
        when(readMatchRepo.findById("m-read")).thenReturn(Optional.of(entity));
        when(readLiveRepo.findByMatchIdOrderByInningsIdAsc("m-read")).thenReturn(storedStates);
        CricketMatchReadService readService = new CricketMatchReadService(
                readMatchRepo, readLiveRepo, new CricketCacheService(32), null, null, objectMapper);

        var response = readService.getMatch("m-read");
        CricketMatchDetail detail = response.data();
        CricketDataStatus status = response.dataStatus();

        assertThat(detail.liveState()).hasSize(1);
        assertThat(detail.liveState().get(0).provider()).isEqualTo(CricketProvider.BIGBALLS);
        assertThat(detail.liveState().get(0).earthpulseFetchedAt()).isEqualTo(oldFetch);
        assertThat(status.lastUpdatedAt()).isEqualTo(oldFetch);
        assertThat(status.stale()).isTrue();
        assertThat(status.dataFreshness().name()).isEqualTo("STALE");
        assertThat(status.degraded()).isFalse();
    }

    private CricketMatchEntity saveMatch(String id, String provider, String providerId,
                                         String primaryProvider, String status, String phase,
                                         String scoreJson) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider(provider);
        entity.setProviderId(providerId);
        entity.setPrimaryProvider(primaryProvider);
        entity.setStatus(status);
        entity.setMatchPhase(phase);
        entity.setFormat("T20");
        entity.setSeries("Phase 5.1 Test Series");
        entity.setHeadline("Alpha vs Beta");
        entity.setScore(scoreJson);
        entity.setScheduledAt(OffsetDateTime.now().minusHours(1));
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        matches.put(id, entity);
        return entity;
    }

    private void saveLiveState(String matchId, String inningsId, Integer runs, Integer wickets,
                               String overs, String runRate, Integer target, String requiredRunRate,
                               String provider, Instant providerRecordedAt, Instant fetchedAt,
                               String matchStatus, String matchPhase) {
        CricketLiveStateEntity entity = new CricketLiveStateEntity();
        entity.setMatchId(matchId);
        entity.setInningsId(inningsId);
        entity.setRuns(runs);
        entity.setWickets(wickets);
        entity.setOvers(overs);
        entity.setRunRate(runRate);
        entity.setTarget(target);
        entity.setRequiredRunRate(requiredRunRate);
        entity.setProvider(provider);
        entity.setProviderRecordedAt(providerRecordedAt);
        entity.setFetchedAt(fetchedAt);
        entity.setUpdatedAt(fetchedAt);
        entity.setMatchStatus(matchStatus);
        entity.setMatchPhase(matchPhase);
        entity.setDataAvailability(CricketAvailability.AVAILABLE.toDbValue());
        liveStates.put(new CricketLiveStateEntity.PK(matchId, inningsId), entity);
    }

    private String scoreJson(String overs, Integer total, Integer wickets, String result,
                             Integer home, Integer away) {
        try {
            return objectMapper.writeValueAsString(new CricketScore(overs, total, wickets, result, home, away));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private CricketScore parseScore(CricketMatchEntity entity) {
        try {
            return objectMapper.readValue(entity.getScore(), CricketScore.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HighlightlyMatchDto highlightlyMatch(String id, String status,
                                                 HighlightlyTeamStateDto home,
                                                 HighlightlyTeamStateDto away) {
        return new HighlightlyMatchDto(
                id, "T20", "2026-12-17T08:00:00Z", status, null,
                new TeamDto("t1", "Alpha", "ALP", null),
                new TeamDto("t2", "Beta", "BET", null),
                null,
                new HighlightlyMatchStateDto(
                        new HighlightlyTeamStatesDto(home, away), null, status));
    }

    private BigBallsMatchDto bigBallsMatch(String id, String status, Integer home, Integer away) {
        return new BigBallsMatchDto(
                id, "cricket", "Phase 5.1 Test Series", "T20", null,
                new TeamDto("t1", "Alpha", "ALP", null),
                new TeamDto("t2", "Beta", "BET", null),
                "2026-12-17T08:00:00Z", status, new BigBallsScoreDto(home, away), null, null);
    }

    private BigBallsMatchStateResponseDto bigBallsState(String id, Integer innings, String overs,
                                                       Integer runs, Integer wickets, String runRate,
                                                       Integer target, String requiredRunRate,
                                                       Integer dlsTarget, String resultMethod,
                                                       String recordedAt, String matchStatus) {
        return new BigBallsMatchStateResponseDto(
                id,
                new BigBallsStateDto(
                        innings,
                        new TeamDto("t1", "Alpha", "ALP", null),
                        overs == null ? null : new BigDecimal(overs),
                        runs,
                        wickets,
                        runRate == null ? null : new BigDecimal(runRate),
                        target,
                        requiredRunRate == null ? null : new BigDecimal(requiredRunRate),
                        dlsTarget,
                        resultMethod,
                        recordedAt),
                new BigBallsStateMetaDto("test", false, true, matchStatus));
    }

    private CricketScoreState scoreState(String inningsId, Integer runs, Integer wickets,
                                         CricketProvider provider) {
        Instant now = Instant.now();
        return new CricketScoreState(inningsId, runs, wickets, "12.0", null, null, null,
                CricketMatchStatus.LIVE, provider, null, now, now, CricketAvailability.AVAILABLE);
    }
}
