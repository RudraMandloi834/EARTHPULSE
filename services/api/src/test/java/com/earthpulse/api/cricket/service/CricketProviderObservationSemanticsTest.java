package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsStateDto;
import com.earthpulse.api.cricket.dto.BigBallsStateMetaDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStatesDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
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
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression coverage for provider observation semantics: fetch time is never
 * used to certify freshness when the provider payload carries no observation
 * timestamp, and an old provider observation is preserved (not replaced by the
 * fetch time) when a payload arrives recently.
 */
class CricketProviderObservationSemanticsTest {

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
    @DisplayName("Big Balls bulk payload with an old updated_at is stored with that old observation, not the fetch time")
    void bigBallsBulkPayloadWithOldUpdatedAtKeepsOldProviderObservation() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-old")).thenReturn(Optional.of("m-old"));
        when(bigBallsClient.fetchLiveScores(anyInt())).thenReturn(new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-old", 100, 90, "live", "2026-12-17T08:00:00Z")),
                List.of(), null));
        CricketMatchEntity entity = saveMatch("m-old", "BIGBALLS", "bb-old", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", null);
        service.refreshLiveSnapshot(10);
        assertThat(entity.getStatusObservedAt()).isEqualTo(Instant.parse("2026-12-17T08:00:00Z"));
    }

    @Test
    @DisplayName("Big Balls bulk payload without updated_at does not certify freshness with the fetch time")
    void bigBallsBulkPayloadWithoutUpdatedAtLeavesObservationNull() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-none")).thenReturn(Optional.of("m-none"));
        when(bigBallsClient.fetchLiveScores(anyInt())).thenReturn(new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-none", 100, 90, "live", null)),
                List.of(), null));
        CricketMatchEntity entity = saveMatch("m-none", "BIGBALLS", "bb-none", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", null);
        service.refreshLiveSnapshot(10);
        assertThat(entity.getStatusObservedAt()).isNull();
    }

    @Test
    @DisplayName("Big Balls /state without recorded_at does not certify freshness with the fetch time")
    void bigBallsStateWithoutRecordedAtLeavesObservationNull() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatch("bb-s")).thenReturn(bigBallsMatch("bb-s", "live", 100, 90));
        when(bigBallsClient.fetchState("bb-s")).thenReturn(
                bigBallsState("bb-s", 1, "10.0", 100, 0, null, null, null, null, null, null, "live"));
        CricketMatchEntity entity = saveMatch("m-s", "BIGBALLS", "bb-s", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", null);
        service.refreshMatchDetail("m-s");
        assertThat(entity.getStatusObservedAt()).isNull();
    }

    @Test
    @DisplayName("Big Balls /state with an old recorded_at keeps that old observation")
    void bigBallsStateWithOldRecordedAtKeepsOldObservation() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatch("bb-old2")).thenReturn(bigBallsMatch("bb-old2", "live", 100, 90));
        when(bigBallsClient.fetchState("bb-old2")).thenReturn(
                bigBallsState("bb-old2", 1, "10.0", 100, 0, null, null, null, null, null,
                        "2026-12-17T08:00:00Z", "live"));
        CricketMatchEntity entity = saveMatch("m-old2", "BIGBALLS", "bb-old2", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", null);
        service.refreshMatchDetail("m-old2");
        assertThat(entity.getStatusObservedAt()).isEqualTo(Instant.parse("2026-12-17T08:00:00Z"));
    }

    @Test
    @DisplayName("Highlightly live payload without an observation timestamp stays UNVERIFIED")
    void highlightlyLiveWithoutObservationIsUnverified() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, "m-hl")).thenReturn(Optional.of("hl-1"));
        when(highlightlyClient.fetchMatch("hl-1")).thenReturn(highlightlyMatch(
                "hl-1", "In Play", new HighlightlyTeamStateDto("142/3", "16.4 ov"), null));
        CricketMatchEntity entity = saveMatch("m-hl", "HIGHLIGHTLY", "hl-1", "HIGHLIGHTLY",
                "SCHEDULED", "NOT_STARTED", null);
        service.refreshMatchDetail("m-hl");
        assertThat(entity.getStatusObservedAt()).isNull();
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
        entity.setSeries("Provider observation semantics test series");
        entity.setHeadline("Alpha vs Beta");
        entity.setScore(scoreJson);
        entity.setScheduledAt(OffsetDateTime.now().minusHours(1));
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        matches.put(id, entity);
        return entity;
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
                id, "cricket", "Provider observation semantics test series", "T20", null,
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
}
