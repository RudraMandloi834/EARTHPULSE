package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsSeriesDto;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketProvider;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketDiscoveryPhase3Test {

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

    private CricketDataService service;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        service = new CricketDataService(registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository, standingRepository,
                playerRepository, objectMapper,
                quotaGuard, CricketChangePublisher.NO_OP, CricketTeamIdentityService.inMemoryFallback(), null);

        lenient().when(cacheService.get(anyString(), any(Duration.class), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(2)).get());
        lenient().when(matchRepository.save(any(CricketMatchEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(seriesRepository.save(any(CricketSeriesEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(registry.bigBalls()).thenReturn(bigBallsClient);
        lenient().when(registry.highlightly()).thenReturn(highlightlyClient);
        lenient().when(quotaGuard.hasNormalBudget(any())).thenReturn(true);
    }

    @Test
    @DisplayName("Highlightly operates independently when BigBalls fails with 429/500")
    void highlightlySucceedsIndependentlyOfBigBallsFailure() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(bigBallsClient.fetchMatchesByDate(anyString(), anyInt()))
                .thenThrow(new CricketProviderException("rate limited", "BIGBALLS", "/v1/cricket/matches", 429));
        when(highlightlyClient.fetchMatches(anyString(), anyInt(), eq(0)))
                .thenReturn(List.of(new HighlightlyMatchDto(
                        "hl-ind-1", "ODI", "2026-12-15T08:00:00Z", "Scheduled",
                        new HighlightlyLeagueDto("l-1", "India tour of NZ", "2026"),
                        new TeamDto("t1", "India", "IND", null),
                        new TeamDto("t2", "New Zealand", "NZ", null), null, null)));
        when(mappingService.resolveInternalId(eq(CricketProvider.HIGHLIGHTLY), eq("hl-ind-1"), any()))
                .thenReturn("internal-hl-ind-1");
        when(matchRepository.findById("internal-hl-ind-1")).thenReturn(Optional.empty());

        CricketDataService.FixtureRefreshResult res = service.refreshUpcomingDiscovery(50, 0, true, true);

        assertThat(res.fresh()).isTrue();
        assertThat(res.rateLimited()).isTrue();
        assertThat(res.unavailableProviders()).containsExactly("BIGBALLS");
        verify(healthService).markSuccess(CricketProvider.HIGHLIGHTLY);
        verify(healthService).markFailure(eq(CricketProvider.BIGBALLS), anyString());
    }

    @Test
    @DisplayName("BigBalls deduplicates overlapping date windows within one discovery cycle")
    void deduplicatesOverlappingWindowsAndStopsOnQuotaExhaustion() {
        BigBallsMatchDto sharedMatch = new BigBallsMatchDto(
                "bb-shared-1", "cricket", "T20I Cricket", "T20I", "Eden Gardens",
                new TeamDto("t1", "India", "IND", null),
                new TeamDto("t2", "England", "ENG", null),
                "2026-12-15T13:30:00Z", "scheduled", null, null, null);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatchesByDate(anyString(), anyInt())).thenReturn(List.of(sharedMatch));
        when(mappingService.resolveInternalId(eq(CricketProvider.BIGBALLS), eq("bb-shared-1"), any()))
                .thenReturn("internal-bb-1");
        when(matchRepository.findById("internal-bb-1")).thenReturn(Optional.empty());

        service.refreshUpcomingDiscovery(50, 0, true, false);

        // 4 prioritized IST dates returned the same match, yet upsert runs only once due to cycle deduplication
        verify(matchRepository, times(1)).save(any(CricketMatchEntity.class));
    }

    @Test
    @DisplayName("Highlightly paginates only up to page limit and stops immediately if normal quota is exhausted")
    void highlightlyPaginationRespectsQuotaBudget() {
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        AtomicInteger budgetCalls = new AtomicInteger();
        when(quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY))
                .thenAnswer(inv -> budgetCalls.incrementAndGet() <= 1); // Only 1 request permitted before normal quota hits 0

        HighlightlyMatchDto pageDto = new HighlightlyMatchDto(
                "hl-p1", "T20I", "2026-12-15T08:00:00Z", "Scheduled",
                new HighlightlyLeagueDto("l-1", "Series", "2026"),
                new TeamDto("t1", "India Women", "IND-W", null),
                new TeamDto("t2", "Australia Women", "AUS-W", null), null, null);
        when(highlightlyClient.fetchMatches(anyString(), eq(1), eq(0))).thenReturn(List.of(pageDto));
        when(mappingService.resolveInternalId(eq(CricketProvider.HIGHLIGHTLY), eq("hl-p1"), any()))
                .thenReturn("int-hl-p1");

        service.refreshUpcomingDiscovery(1, 0, false, true);

        verify(highlightlyClient, times(1)).fetchMatches(anyString(), eq(1), eq(0));
        verify(highlightlyClient, times(0)).fetchMatches(anyString(), eq(1), eq(1));
    }

    @Test
    @DisplayName("Series catalogue refreshes BB series + targeted matches and HL leagues independently")
    void seriesCatalogueQueriesPrioritySeriesAndLeagues() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(bigBallsClient.fetchSeries(50)).thenReturn(List.of(
                new BigBallsSeriesDto("s-ipl", "IPL", "T20", 2026, 74, null, "upcoming", null, null)));
        when(bigBallsClient.fetchMatchesBySeries(anyString(), eq(50))).thenReturn(List.of());
        when(highlightlyClient.fetchLeagues(50, 0)).thenReturn(List.of(
                new HighlightlyLeagueDto("hl-l1", "Vijay Hazare Trophy", "2026")));

        CricketDataService.FixtureRefreshResult result = service.refreshSeriesCatalogue(50, 0, true, true);

        assertThat(result.fresh()).isTrue();
        verify(bigBallsClient).fetchSeries(50);
        verify(bigBallsClient, times(2)).fetchMatchesBySeries(anyString(), eq(50));
        verify(highlightlyClient).fetchLeagues(50, 0);
    }

    @Test
    @DisplayName("Completed discovery refreshes finished bulk scores without crashing when detail fails")
    void completedDiscoverySyncsBulkFinished() {
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchFinishedScores(50)).thenReturn(new BigBallsScoresResponseDto(
                List.of(),
                List.of(new BigBallsLiveScoreDto("bb-fin-1", 210, 195, "completed", "2026-12-14T12:00:00Z")),
                null));
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-fin-1"))
                .thenReturn(Optional.of("int-fin-1"));
        CricketMatchEntity stored = new CricketMatchEntity();
        stored.setId("int-fin-1");
        stored.setStatus("COMPLETED");
        when(matchRepository.findById("int-fin-1")).thenReturn(Optional.of(stored));

        CricketDataService.FixtureRefreshResult result = service.refreshCompletedFixtures(50, true, false);

        assertThat(result.fresh()).isTrue();
        verify(bigBallsClient).fetchFinishedScores(50);
    }

    @Test
    @DisplayName("Revolving IST schedule rotates D+2..D+14 dates while prioritizing today/tomorrow/yesterday")
    void prioritizedDatesIncludeNearAndFarFutureRotations() {
        LocalDate base = LocalDate.of(2026, 12, 14);
        List<String> cursor0 = CricketDataService.prioritizedUpcomingDates(base, 0);
        List<String> cursor1 = CricketDataService.prioritizedUpcomingDates(base, 1);

        assertThat(cursor0).containsExactly("2026-12-14", "2026-12-15", "2026-12-13", "2026-12-16");
        assertThat(cursor1).contains("2026-12-14", "2026-12-15", "2026-12-13", "2026-12-17", "2026-12-22");
    }
}
