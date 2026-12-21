package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsBattingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsBowlingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsInningsDto;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardMetaDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketCompetition;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.TeamRef;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketDataServiceTest {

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

    private ObjectMapper objectMapper;
    private CricketDataService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        service = new CricketDataService(registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository, standingRepository,
                playerRepository, objectMapper);

        lenient().when(cacheService.get(anyString(), any(Duration.class), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(2)).get());
        lenient().when(cacheService.getStaleWhileRevalidate(anyString(), any(Duration.class), any(Duration.class), any(), any()))
                .thenAnswer(invocation -> new CricketCacheService.CachedResult<>(
                        ((Supplier<?>) invocation.getArgument(3)).get(),
                        CricketCacheService.CacheState.MISS,
                        Instant.now()));
        lenient().when(matchRepository.save(any(CricketMatchEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(scorecardRepository.save(any(CricketScorecardEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(registry.bigBalls()).thenReturn(bigBallsClient);
        lenient().when(registry.highlightly()).thenReturn(highlightlyClient);
        lenient().when(liveStateRepository.findByMatchIdOrderByInningsIdAsc(anyString())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Big Balls score replaces a conflicting Highlightly score and the disagreement is recorded")
    void bigBallsIsAuthoritativeForLiveScores() throws Exception {
        CricketMatchEntity stored = storedMatch();
        BigBallsMatchDto dto = bigBallsMatch(120, 90);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(mappingService.resolveInternalId(eq(CricketProvider.BIGBALLS), eq("bb-1"), any()))
                .thenReturn("internal-1");
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        when(matchRepository.findAllByOrderByScheduledAtAsc()).thenReturn(List.of(stored));
        when(bigBallsClient.fetchMatches(5)).thenReturn(List.of(dto));

        service.refreshScheduledFixtures(5);
        CricketResponse<List<CricketMatch>> response = service.getMatches(null, 5);

        assertThat(response.data()).hasSize(1);
        assertThat(response.data().get(0).score().total()).isEqualTo(120);
        // Phase 4.2.2 guard: preserve existing canonical Highlightly identity while still accepting Big Balls authoritative score
        assertThat(stored.getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getProviderId()).isEqualTo("hl-1");
        assertThat(stored.getPrimaryProvider()).isEqualTo("HIGHLIGHTLY");
        verify(conflictService).recordScoreDiscrepancy(eq("internal-1"),
                eq(CricketProvider.BIGBALLS), any(CricketScore.class), any(Instant.class),
                eq(CricketProvider.HIGHLIGHTLY), any(CricketScore.class), isNull());
    }

    @Test
    @DisplayName("Provider failure records failure health while DB read serves stored matches marked degraded and stale without waiting")
    void returnsStoredMatchesWhenProviderFails() throws Exception {
        CricketMatchEntity stored = storedMatch();
        stored.setUpdatedAt(Instant.now().minusSeconds(600));
        CricketProviderHealthEntity down = new CricketProviderHealthEntity();
        down.setProvider("BIGBALLS");
        down.setStatus("DOWN");
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatches(5))
                .thenThrow(new CricketProviderException("upstream failed", "BIGBALLS", "/v1/cricket/matches", 500));
        when(healthService.findHealth(CricketProvider.BIGBALLS)).thenReturn(Optional.of(down));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of(stored));

        CricketDataService.FixtureRefreshResult refresh = service.refreshScheduledFixtures(5);
        assertThat(refresh.fresh()).isFalse();
        verify(healthService).markFailure(eq(CricketProvider.BIGBALLS), anyString());

        CricketResponse<List<CricketMatch>> response = service.getMatches(CricketMatchStatus.SCHEDULED, 5);

        assertThat(response.data()).hasSize(1);
        assertThat(response.dataStatus().degraded()).isTrue();
        assertThat(response.dataStatus().stale()).isTrue();
        assertThat(response.dataStatus().unavailableProviders()).containsExactly("BIGBALLS");
    }

    @Test
    @DisplayName("Live bulk scores update stored matches without per-match detail calls")
    void liveBulkUpdatesScores() throws Exception {
        CricketMatchEntity stored = storedMatch();
        BigBallsScoresResponseDto scores = new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-1", 50, 40, "live", Instant.now().toString())),
                List.of(), null);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5)).thenReturn(scores);
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-1")).thenReturn(Optional.of("internal-1"));
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(stored));

        service.refreshLiveSnapshot(5);
        CricketResponse<List<CricketMatch>> response = service.getLive(5);

        assertThat(response.data()).hasSize(1);
        assertThat(response.data().get(0).score().total()).isEqualTo(50);
        assertThat(response.data().get(0).status()).isEqualTo(CricketMatchStatus.LIVE);
        assertThat(stored.getStatusProvider()).isEqualTo("BIGBALLS");
        assertThat(stored.getStatusObservedAt()).isNotNull();
        verify(bigBallsClient, never()).fetchMatch(anyString());
    }

    @Test
    @DisplayName("Out-of-order older Big Balls bulk snapshot never overwrites a newer status or score")
    void outOfOrderBulkSnapshotIsIgnored() throws Exception {
        CricketMatchEntity stored = storedMatch();
        stored.setProvider("BIGBALLS");
        stored.setProviderId("bb-1");
        stored.setPrimaryProvider("BIGBALLS");
        stored.setStatusProvider("BIGBALLS");
        Instant observed = Instant.now().minusSeconds(30);
        stored.setStatusObservedAt(observed);
        stored.setScore(objectMapper.writeValueAsString(
                new CricketScore("20.0", 121, 4, null, 90, 121)));
        BigBallsScoresResponseDto scores = new BigBallsScoresResponseDto(
                List.of(new BigBallsLiveScoreDto("bb-1", 999, 0, "scheduled",
                        Instant.now().minusSeconds(3600).toString())),
                List.of(), null);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchLiveScores(5)).thenReturn(scores);
        when(mappingService.findInternalId(CricketProvider.BIGBALLS, "bb-1"))
                .thenReturn(Optional.of("internal-1"));
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));

        service.refreshLiveSnapshot(5);

        assertThat(stored.getStatus()).isEqualTo("LIVE");
        assertThat(stored.getStatusObservedAt()).isEqualTo(observed);
        assertThat(stored.getScore()).contains("\"total\":121");
        assertThat(stored.getScore()).doesNotContain("999");
    }

    @Test
    @DisplayName("Secondary Highlightly status never overwrites Big Balls authority and records the disagreement")
    void highlightlyNeverOverwritesBigBallsStatus() throws Exception {
        CricketMatchEntity stored = storedMatch();
        stored.setProvider("BIGBALLS");
        stored.setProviderId("bb-1");
        stored.setPrimaryProvider("BIGBALLS");
        stored.setStatusProvider("BIGBALLS");
        Instant observed = Instant.now().minusSeconds(30);
        stored.setStatusObservedAt(observed);
        stored.setRawStatus("live");
        stored.setMatchPhase("LIVE");
        HighlightlyMatchDto dto = new HighlightlyMatchDto("hl-1", "ODI",
                "2026-12-13T09:30:00Z", "scheduled",
                new HighlightlyLeagueDto("league-1", "Test ODI Series", null),
                new TeamDto("team-a", "Alpha", "ALP", null),
                new TeamDto("team-b", "Beta", "BET", null), null, null);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(bigBallsClient.fetchMatches(5))
                .thenThrow(new CricketProviderException("upstream failed", "BIGBALLS", "/v1/cricket/matches", 500));
        when(highlightlyClient.fetchMatches(anyString(), eq(50), eq(0))).thenReturn(List.of(dto));
        when(mappingService.resolveInternalId(eq(CricketProvider.HIGHLIGHTLY), eq("hl-1"), any()))
                .thenReturn("internal-1");
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));

        service.refreshScheduledFixtures(5);

        assertThat(stored.getStatus()).isEqualTo("LIVE");
        assertThat(stored.getMatchPhase()).isEqualTo("LIVE");
        assertThat(stored.getStatusProvider()).isEqualTo("BIGBALLS");
        assertThat(stored.getStatusObservedAt()).isEqualTo(observed);
        assertThat(stored.getRawStatus()).isEqualTo("live");
        verify(conflictService).recordFieldDiscrepancy(eq("internal-1"), eq("status"),
                eq(CricketProvider.BIGBALLS), eq("LIVE"),
                eq(CricketProvider.HIGHLIGHTLY), eq("SCHEDULED"));
    }

    @Test
    @DisplayName("Highlightly supplies fixtures when Big Balls is unavailable")
    void highlightlyFallbackForScheduledMatches() throws Exception {
        HighlightlyMatchDto dto = new HighlightlyMatchDto("hl-9", "ODI",
                "2026-12-13T09:30:00Z", "scheduled",
                new HighlightlyLeagueDto("league-1", "Test ODI Series", null),
                new TeamDto("team-a", "Alpha", "ALP", null),
                new TeamDto("team-b", "Beta", "BET", null), null, null);
        CricketMatchEntity saved = new CricketMatchEntity();
        saved.setId("internal-9");
        saved.setFormat("ODI");
        saved.setStatus("SCHEDULED");
        saved.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null))));

        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(false);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(highlightlyClient.fetchMatches(anyString(), eq(50), eq(0))).thenReturn(List.of(dto));
        when(mappingService.resolveInternalId(eq(CricketProvider.HIGHLIGHTLY), eq("hl-9"), any()))
                .thenReturn("internal-9");
        when(matchRepository.findById("internal-9")).thenReturn(Optional.empty());
        when(matchRepository.save(any(CricketMatchEntity.class))).thenReturn(saved);
        when(matchRepository.findAllByOrderByScheduledAtAsc()).thenReturn(List.of(saved));

        CricketDataService.FixtureRefreshResult refresh = service.refreshScheduledFixtures(5);
        assertThat(refresh.fresh()).isTrue();
        assertThat(refresh.unavailableProviders()).containsExactly("BIGBALLS");

        CricketResponse<List<CricketMatch>> response = service.getMatches(null, 5);

        assertThat(response.data()).hasSize(1);
        assertThat(response.data().get(0).id()).isEqualTo("internal-9");
        verify(highlightlyClient).fetchMatches(anyString(), eq(50), eq(0));
        verify(matchRepository).save(any(CricketMatchEntity.class));
    }

    @Test
    @DisplayName("Scorecard failure falls back to the stored scorecard with a stale marker")
    void scorecardFallsBackToStoredData() throws Exception {
        CricketMatchEntity stored = storedMatch();
        CricketScorecardEntity storedScorecard = new CricketScorecardEntity();
        storedScorecard.setMatchId("internal-1");
        storedScorecard.setAvailability(CricketAvailability.AVAILABLE.name());
        storedScorecard.setInnings(objectMapper.writeValueAsString(List.of(
                new com.earthpulse.api.cricket.model.CricketInnings("Alpha", "10.0", 90, 2, List.of(), List.of()))));
        storedScorecard.setUpdatedAt(Instant.now());

        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "internal-1")).thenReturn(Optional.of("bb-1"));
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchScorecard("bb-1"))
                .thenThrow(new CricketProviderException("upstream failed", "BIGBALLS", "/scorecard", 500));
        when(scorecardRepository.findById("internal-1")).thenReturn(Optional.of(storedScorecard));

        var refresh = service.refreshService().refreshScorecard("internal-1");
        assertThat(refresh.value().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(refresh.stale()).isTrue();
        assertThat(refresh.unavailableProviders()).containsExactly("BIGBALLS");
    }

    @Test
    @DisplayName("Stored scorecard is served immediately from database without mapping or provider wait")
    void storedScorecardServedWithoutMapping() throws Exception {
        CricketMatchEntity stored = storedMatch();
        CricketScorecardEntity storedScorecard = new CricketScorecardEntity();
        storedScorecard.setMatchId("internal-1");
        storedScorecard.setAvailability(CricketAvailability.AVAILABLE.name());
        storedScorecard.setInnings(objectMapper.writeValueAsString(List.of(
                new com.earthpulse.api.cricket.model.CricketInnings("Alpha", "10.0", 90, 2, List.of(), List.of()))));
        storedScorecard.setUpdatedAt(Instant.now());

        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "internal-1"))
                .thenReturn(Optional.empty());
        when(scorecardRepository.findById("internal-1")).thenReturn(Optional.of(storedScorecard));

        CricketResponse<CricketScorecard> response = service.getScorecard("internal-1");

        assertThat(response.data().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(response.dataStatus().stale()).isTrue();
        verify(bigBallsClient, never()).fetchScorecard(anyString());
    }

    @Test
    @DisplayName("Entity Big Balls provider id is used during scorecard refresh when the mapping row is missing")
    void scorecardUsesEntityProviderIdWithoutMapping() throws Exception {
        CricketMatchEntity stored = storedMatch();
        stored.setProvider("BIGBALLS");
        stored.setProviderId("bb-entity-1");
        stored.setPrimaryProvider("BIGBALLS");

        BigBallsScorecardResponseDto dto = new BigBallsScorecardResponseDto("bb-entity-1",
                List.of(new BigBallsInningsDto(1, "Alpha", null,
                        List.of(new BigBallsBattingRowDto("p1", "A Player", 42, 30, 4, 1, "140.00", "bowled", "b1")),
                        List.of(new BigBallsBowlingRowDto("b1", "B Bowler", "4.0", 0, 42, 1, "10.50", 0, 0)))),
                new BigBallsScorecardMetaDto(true, "stored", false));

        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "internal-1"))
                .thenReturn(Optional.empty());
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchScorecard("bb-entity-1")).thenReturn(dto);
        when(scorecardRepository.findById("internal-1")).thenReturn(Optional.empty());

        var refresh = service.refreshService().refreshScorecard("internal-1");

        assertThat(refresh.value().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(refresh.value().innings()).hasSize(1);
        assertThat(refresh.value().innings().get(0).batting()).hasSize(1);
        assertThat(refresh.value().innings().get(0).bowling().get(0).wickets()).isEqualTo(1);
        verify(bigBallsClient).fetchScorecard("bb-entity-1");
    }

    @Test
    @DisplayName("A stale LIVE match with a completed result is served as COMPLETED")
    void staleLiveWithResultServedAsCompleted() throws Exception {
        CricketMatchEntity stored = storedMatch();
        stored.setStatus("LIVE");
        stored.setScore(objectMapper.writeValueAsString(
                new CricketScore(null, 116, 7, "Sri Lanka U19 won by 89 runs", 205, 116)));

        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));

        CricketResponse<com.earthpulse.api.cricket.model.CricketMatchDetail> response = service.getMatch("internal-1");

        assertThat(response.data().match().status()).isEqualTo(CricketMatchStatus.COMPLETED);
    }

    @Test
    @DisplayName("A corrected Big Balls score may move down and replaces the prior value without a false conflict")
    void correctsScoreRegression() throws Exception {
        CricketMatchEntity stored = storedBigBallsMatch();
        BigBallsMatchDto dto = bigBallsMatch(140, 100);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(mappingService.resolveInternalId(eq(CricketProvider.BIGBALLS), eq("bb-1"), any()))
                .thenReturn("internal-1");
        when(matchRepository.findById("internal-1")).thenReturn(Optional.of(stored));
        when(matchRepository.findAllByOrderByScheduledAtAsc()).thenReturn(List.of(stored));
        when(bigBallsClient.fetchMatches(5)).thenReturn(List.of(dto));

        service.refreshScheduledFixtures(5);
        CricketResponse<List<CricketMatch>> response = service.getMatches(null, 5);

        assertThat(response.data().get(0).score().total()).isEqualTo(140);
        verify(conflictService, never()).recordScoreDiscrepancy(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Competition discovery derives real counts from persisted matches without provider calls")
    void derivesCompetitionCountsFromStoredMatches() throws Exception {
        CricketMatchEntity live = storedMatch();
        CricketMatchEntity scheduled = storedMatch();
        scheduled.setId("internal-2");
        scheduled.setStatus("SCHEDULED");
        when(matchRepository.findAllByOrderByScheduledAtAsc()).thenReturn(List.of(live, scheduled));

        CricketResponse<List<CricketCompetition>> response = service.getCompetitions(10);

        assertThat(response.data()).hasSize(1);
        CricketCompetition competition = response.data().get(0);
        assertThat(competition.name()).isEqualTo("Test ODI Series");
        assertThat(competition.format()).isEqualTo(CricketMatchFormat.ODI);
        assertThat(competition.matchCount()).isEqualTo(2);
        assertThat(competition.liveCount()).isEqualTo(1);
        assertThat(competition.upcomingCount()).isEqualTo(1);
        assertThat(competition.completedCount()).isZero();
        verifyNoInteractions(bigBallsClient, highlightlyClient);
    }

    private CricketMatchEntity storedBigBallsMatch() throws Exception {
        CricketMatchEntity entity = storedMatch();
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-1");
        entity.setPrimaryProvider("BIGBALLS");
        entity.setScore(objectMapper.writeValueAsString(
                new CricketScore(null, 150, 5, null, 150, 100)));
        return entity;
    }

    private CricketMatchEntity storedMatch() throws Exception {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId("internal-1");
        entity.setProvider("HIGHLIGHTLY");
        entity.setProviderId("hl-1");
        entity.setPrimaryProvider("HIGHLIGHTLY");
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
        entity.setStatusProvider("HIGHLIGHTLY");
        entity.setStatusObservedAt(Instant.now());
        return entity;
    }

    private BigBallsMatchDto bigBallsMatch(int home, int away) {
        return new BigBallsMatchDto("bb-1", "cricket", "Test ODI Series", "ODI", null,
                new TeamDto("team-a", "Alpha", "ALP", null),
                new TeamDto("team-b", "Beta", "BET", null),
                "2026-12-13T08:30:00Z", "live",
                new BigBallsScoreDto(home, away), null, null);
    }
}
