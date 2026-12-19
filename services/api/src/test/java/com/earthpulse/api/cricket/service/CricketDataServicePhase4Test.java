package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.quota.CricketQuotaExceededException;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketDataServicePhase4Test {

    @Mock private CricketProviderRegistry registry;
    @Mock private CricketProviderMappingService mappingService;
    @Mock private CricketConflictService conflictService;
    @Mock private CricketProviderHealthService healthService;
    @Mock private CricketCacheService cacheService;
    @Mock private CricketMatchRepository matchRepository;
    @Mock private CricketLiveStateRepository liveStateRepository;
    @Mock private CricketScorecardRepository scorecardRepository;
    @Mock private CricketSeriesRepository seriesRepository;
    @Mock private CricketStandingRepository standingRepository;
    @Mock private CricketPlayerRepository playerRepository;
    @Mock private BigBallsCricketClient bigBallsClient;
    @Mock private HighlightlyCricketClient highlightlyClient;
    @Mock private CricketQuotaGuard quotaGuard;
    @Mock private CricketChangePublisher changePublisher;

    private ObjectMapper objectMapper;
    private CricketDataService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        service = new CricketDataService(registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository, standingRepository,
                playerRepository, objectMapper, quotaGuard, changePublisher);
        lenient().when(cacheService.get(anyString(), any(Duration.class), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(2)).get());
        lenient().when(matchRepository.save(any(CricketMatchEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(registry.bigBalls()).thenReturn(bigBallsClient);
        lenient().when(registry.highlightly()).thenReturn(highlightlyClient);
        lenient().when(liveStateRepository.findByMatchIdOrderByInningsIdAsc(anyString())).thenReturn(List.of());
    }

    @Test
    @DisplayName("A failed live refresh never overwrites the last known good score")
    void failedRefreshKeepsStoredScore() throws Exception {
        CricketMatchEntity stored = storedMatch();
        String originalScore = stored.getScore();
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5))
                .thenThrow(new CricketProviderException("upstream failed", "BIGBALLS", "/scores", 503));

        CricketDataService.LiveRefreshResult result = service.refreshLiveSnapshot(5);

        assertThat(result.snapshotAvailable()).isFalse();
        assertThat(result.unavailableProviders()).containsExactly("BIGBALLS");
        assertThat(stored.getScore()).isEqualTo(originalScore);
        verify(matchRepository, never()).save(any());
        verify(quotaGuard).recordFailure(CricketProvider.BIGBALLS, false);
        verify(quotaGuard, never()).recordSuccess(any());
        verify(healthService).markFailure(eq(CricketProvider.BIGBALLS), anyString());
    }

    @Test
    @DisplayName("A live bulk refresh records quota success and publishes a material change")
    void liveRefreshRecordsQuotaAndPublishesChange() throws Exception {
        CricketMatchEntity stored = storedMatch();
        BigBallsScoresResponseDto scores = new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-1", 130, 95, "live", "2026-12-13T09:00:00Z")),
                List.of(), null);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5)).thenReturn(scores);
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-1")).thenReturn(Optional.of("internal-1"));
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));

        CricketDataService.LiveRefreshResult result = service.refreshLiveSnapshot(5);

        assertThat(result.snapshotAvailable()).isTrue();
        assertThat(result.matchesUpdated()).isEqualTo(1);
        verify(quotaGuard).acquire(CricketProvider.BIGBALLS, true);
        verify(quotaGuard).recordSuccess(CricketProvider.BIGBALLS);
        verify(changePublisher).matchChanged(any(CricketMatch.class), any(CricketMatch.class),
                eq(CricketProvider.BIGBALLS), any(), any());
        assertThat(stored.getMatchPhase()).isEqualTo("LIVE");
    }

    @Test
    @DisplayName("Quota exhaustion is handled as a provider failure without calling the provider")
    void quotaExhaustionDoesNotCallProvider() throws Exception {
        CricketMatchEntity stored = storedMatch();
        String originalScore = stored.getScore();
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        org.mockito.Mockito.doThrow(new CricketQuotaExceededException(CricketProvider.BIGBALLS))
                .when(quotaGuard).acquire(CricketProvider.BIGBALLS, true);

        CricketDataService.LiveRefreshResult result = service.refreshLiveSnapshot(5);

        assertThat(result.snapshotAvailable()).isFalse();
        assertThat(result.rateLimited()).isTrue();
        assertThat(stored.getScore()).isEqualTo(originalScore);
        verify(bigBallsClient, never()).fetchLiveScores(anyInt());
    }

    @Test
    @DisplayName("A quota-tracked provider success is only recorded after the call returns")
    void recordsSuccessAfterProviderCall() throws Exception {
        CricketMatchEntity stored = storedMatch();
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5)).thenReturn(new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-1", 130, 95, "live", "2026-12-13T09:00:00Z")),
                List.of(), null));
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-1")).thenReturn(Optional.of("internal-1"));
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));

        service.refreshLiveSnapshot(5);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(quotaGuard, bigBallsClient);
        order.verify(quotaGuard).acquire(CricketProvider.BIGBALLS, true);
        order.verify(bigBallsClient).fetchLiveScores(5);
        order.verify(quotaGuard).recordSuccess(CricketProvider.BIGBALLS);
    }

    @Test
    @DisplayName("A rate-limited provider response is recorded as a rate limit, not a plain failure")
    void rateLimitIsRecordedSeparately() throws Exception {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5))
                .thenThrow(new CricketProviderException("too many requests", "BIGBALLS", "/scores", 429));

        CricketDataService.LiveRefreshResult result = service.refreshLiveSnapshot(5);

        assertThat(result.rateLimited()).isTrue();
        verify(quotaGuard).recordFailure(CricketProvider.BIGBALLS, true);
    }

    @Test
    @DisplayName("Unchanged bulk scores do not produce a change event")
    void unchangedScoresProduceNoEvent() throws Exception {
        CricketMatchEntity stored = storedMatch();
        stored.setScore(objectMapper.writeValueAsString(
                new CricketScore(null, 121, null, null, 90, 121)));
        BigBallsScoresResponseDto scores = new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-1", 90, 121, "live",
                        "2026-12-13T09:00:00Z")), List.of(), null);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5)).thenReturn(scores);
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-1")).thenReturn(Optional.of("internal-1"));
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        com.earthpulse.api.cricket.event.CricketEventBus bus =
                org.mockito.Mockito.mock(com.earthpulse.api.cricket.event.CricketEventBus.class);
        com.earthpulse.api.cricket.event.CricketEventService eventService =
                new com.earthpulse.api.cricket.event.CricketEventService(
                        bus, new com.earthpulse.api.cricket.event.CricketEventIdGenerator(""));
        CricketDataService eventful = new CricketDataService(registry, mappingService, conflictService,
                healthService, cacheService, matchRepository, liveStateRepository, scorecardRepository,
                seriesRepository, standingRepository, playerRepository, objectMapper,
                quotaGuard, eventService);

        eventful.refreshLiveSnapshot(5);

        verify(bus, never()).publish(any());
    }

    @Test
    @DisplayName("A fixture refresh failure reports no fresh data and keeps quota accounting accurate")
    void failedFixtureRefreshIsIsolated() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatches(50))
                .thenThrow(new CricketProviderException("upstream failed", "BIGBALLS", "/matches", 500));

        CricketDataService.FixtureRefreshResult result = service.refreshScheduledFixtures(50);

        assertThat(result.fresh()).isFalse();
        assertThat(result.unavailableProviders()).contains("BIGBALLS");
        verify(quotaGuard).recordFailure(CricketProvider.BIGBALLS, false);
        verify(matchRepository, never()).save(any());
    }

    private CricketMatchEntity storedMatch() throws Exception {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId("internal-1");
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-1");
        entity.setPrimaryProvider("BIGBALLS");
        entity.setStatus("LIVE");
        entity.setFormat("ODI");
        entity.setSeries("Test ODI Series");
        entity.setHeadline("Alpha vs Beta");
        entity.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null))));
        entity.setScore(objectMapper.writeValueAsString(
                new CricketScore(null, 121, 4, null, 90, 121)));
        entity.setScheduledAt(OffsetDateTime.parse("2026-12-13T08:30:00Z"));
        entity.setUpdatedAt(Instant.now());
        return entity;
    }
}
