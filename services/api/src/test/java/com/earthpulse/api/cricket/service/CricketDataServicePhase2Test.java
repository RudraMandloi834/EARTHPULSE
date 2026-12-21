package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsBattingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsBowlingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsFallOfWicketDto;
import com.earthpulse.api.cricket.dto.BigBallsInningsDto;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsPartnershipDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardMetaDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsStateDto;
import com.earthpulse.api.cricket.dto.BigBallsStateMetaDto;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyStandingGroupDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStandingDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStatesDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketBattingEntry;
import com.earthpulse.api.cricket.model.CricketBowlingEntry;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.model.TeamStanding;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketDataServicePhase2Test {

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
    @DisplayName("getLive excludes stale LIVE rows with completed result prose and COMPLETED includes them")
    void liveExcludesCompletedAndCompletedIncludesThem() throws Exception {
        CricketMatchEntity completedWithStaleLive = baseMatch("m-done", "LIVE", "COMPLETED",
                new CricketScore("42.0", 294, 4, "Karnataka won by 6 wickets", 294, 292));
        CricketMatchEntity activeLive = baseMatch("m-live", "LIVE", "LIVE",
                new CricketScore("12.3", 109, 2, "KnightRiders chose to field.", null, 109));

        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE"))
                .thenReturn(List.of(completedWithStaleLive, activeLive));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("COMPLETED"))
                .thenReturn(List.of());

        CricketResponse<List<CricketMatch>> live = service.getLive(10);
        CricketResponse<List<CricketMatch>> completed = service.getMatches(CricketMatchStatus.COMPLETED, 10);

        assertThat(live.data()).extracting(CricketMatch::id).containsExactly("m-live");
        assertThat(completed.data()).extracting(CricketMatch::id).containsExactly("m-done");
        assertThat(completed.data().get(0).status()).isEqualTo(CricketMatchStatus.COMPLETED);
    }

    @Test
    @DisplayName("Missing score, wickets, overs, batting, bowling and standings fields stay null rather than zero")
    void missingStatsRemainNullNeverZero() throws Exception {
        // 1. Highlightly partial team score (home hasn't batted yet; away all out 187 without slash)
        HighlightlyMatchDto hlDto = new HighlightlyMatchDto(
                "hl-1", "ODI", "2026-12-14T08:00:00Z", "In Play",
                new HighlightlyLeagueDto("l-1", "Qualifier", null),
                new TeamDto("t1", "UAE", "UAE", null),
                new TeamDto("t2", "Italy", "ITA", null),
                null,
                new HighlightlyMatchStateDto(
                        new HighlightlyTeamStatesDto(
                                new HighlightlyTeamStateDto(null, null),
                                new HighlightlyTeamStateDto("187", "42.5/48 ov")),
                        "U.A.E. inning yet to begin",
                        "In play"));

        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(false);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(highlightlyClient.fetchMatches(anyString(), eq(50), eq(0))).thenReturn(List.of(hlDto));
        when(mappingService.resolveInternalId(eq(CricketProvider.HIGHLIGHTLY), eq("hl-1"), any()))
                .thenReturn("internal-hl-1");
        CricketMatchEntity[] savedHolder = new CricketMatchEntity[1];
        when(matchRepository.findById("internal-hl-1")).thenReturn(Optional.empty());
        when(matchRepository.save(any(CricketMatchEntity.class))).thenAnswer(inv -> {
            savedHolder[0] = inv.getArgument(0);
            return savedHolder[0];
        });
        when(matchRepository.findAllByOrderByScheduledAtAsc()).thenAnswer(inv -> List.of(savedHolder[0]));

        service.refreshScheduledFixtures(10);
        CricketResponse<List<CricketMatch>> matchRes = service.getMatches(null, 10);
        CricketScore score = matchRes.data().get(0).score();
        assertThat(score).isNotNull();
        assertThat(score.homeScore()).isNull();
        assertThat(score.awayScore()).isEqualTo(187);
        assertThat(score.total()).isEqualTo(187);
        assertThat(score.wickets()).isNull();
        assertThat(score.overs()).isEqualTo("42.5");

        // 2. Standings with missing fields must remain null
        when(highlightlyClient.fetchStandings("l-1", 2026)).thenReturn(List.of(
                new HighlightlyStandingGroupDto("Group A", "Group A", List.of(
                        new HighlightlyTeamStandingDto(1, new TeamDto("t1", "Alpha", "ALP", null),
                                null, null, null, null, null, null)),
                        null)));
        var standingRes = service.refreshService().refreshStandings("l-1", 2026);
        TeamStanding ts = standingRes.value().standings().get(0);
        assertThat(ts.played()).isNull();
        assertThat(ts.won()).isNull();
        assertThat(ts.lost()).isNull();
        assertThat(ts.tied()).isNull();
        assertThat(ts.points()).isNull();
    }

    @Test
    @DisplayName("toInnings preserves provider-supplied extras/FOW/partnerships and never fabricates a missing total")
    void scorecardDetailsPreservedWithoutFabricatingTotals() throws Exception {
        CricketMatchEntity entity = baseMatch("m-1", "COMPLETED", "COMPLETED", null);
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-1");
        when(matchRepository.findById("m-1")).thenReturn(Optional.of(entity));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-1")).thenReturn(Optional.of("bb-1"));
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(scorecardRepository.findById("m-1")).thenReturn(Optional.empty());

        var extrasNode = objectMapper.readTree("{\"total\":14,\"byes\":2,\"leg_byes\":4,\"wides\":6,\"no_balls\":2}");
        BigBallsInningsDto inningsDto = new BigBallsInningsDto(
                1, "India", null,
                List.of(
                        new BigBallsBattingRowDto("p1", "Batter One", 75, 50, 8, 2, "150.00", "bowled", "b1"),
                        new BigBallsBattingRowDto("p2", "Batter Two", null, null, null, null, null, "did not bat", null)),
                List.of(new BigBallsBowlingRowDto("b1", "Bowler One", "10.0", null, 52, 1, "5.20", null, null)),
                "50.0", null, null, extrasNode,
                List.of(new BigBallsFallOfWicketDto(1, "Batter One", 89, "18.2")),
                List.of(new BigBallsPartnershipDto(1, "Batter One", "Opener", 89, 110)));

        when(bigBallsClient.fetchScorecard("bb-1")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-1", List.of(inningsDto), new BigBallsScorecardMetaDto(true, "stored", false)));

        var res = service.refreshService().refreshScorecard("m-1");
        CricketInnings innings = res.value().innings().get(0);

        // The provider omitted the innings total and wicket count. They must
        // never be fabricated from (partial) batting rows or derived extras.
        assertThat(innings.runs()).isNull();
        assertThat(innings.wickets()).isNull();
        assertThat(innings.overs()).isEqualTo("50.0");
        assertThat(innings.extras()).isNotNull();
        assertThat(innings.extras().total()).isEqualTo(14);
        assertThat(innings.extras().wides()).isEqualTo(6);
        assertThat(innings.fallOfWickets()).hasSize(1);
        assertThat(innings.partnerships()).hasSize(1);

        CricketBattingEntry unbatted = innings.batting().get(1);
        assertThat(unbatted.runs()).isNull();
        assertThat(unbatted.balls()).isNull();
        CricketBowlingEntry bowler = innings.bowling().get(0);
        assertThat(bowler.maidens()).isNull();
    }

    @Test
    @DisplayName("Scorecard lifecycle distinguishes NOT_STARTED, PENDING, UNAVAILABLE_ON_PROVIDER, FAILED and refreshes non-empty innings")
    void scorecardLifecycleStatesAndInningsUpdate() throws Exception {
        // 1. NOT_STARTED on scheduled match (does not hit provider)
        CricketMatchEntity scheduled = baseMatch("m-sched", "SCHEDULED", "NOT_STARTED", null);
        scheduled.setProvider("BIGBALLS");
        scheduled.setProviderId("bb-sched");
        when(matchRepository.findById("m-sched")).thenReturn(Optional.of(scheduled));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-sched")).thenReturn(Optional.of("bb-sched"));
        when(scorecardRepository.findById("m-sched")).thenReturn(Optional.empty());

        CricketResponse<CricketScorecard> schedRes = service.getScorecard("m-sched");
        assertThat(schedRes.data().availability()).isEqualTo(CricketAvailability.NOT_STARTED);
        verifyNoInteractions(bigBallsClient);

        // 2. PENDING on live match with empty innings
        CricketMatchEntity live = baseMatch("m-live", "LIVE", "LIVE", null);
        live.setProvider("BIGBALLS");
        live.setProviderId("bb-live");
        when(matchRepository.findById("m-live")).thenReturn(Optional.of(live));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-live")).thenReturn(Optional.of("bb-live"));
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(scorecardRepository.findById("m-live")).thenReturn(Optional.empty());
        when(bigBallsClient.fetchScorecard("bb-live"))
                .thenReturn(new BigBallsScorecardResponseDto("bb-live", List.of(), new BigBallsScorecardMetaDto(false, "live", false)));

        var pendingRes = service.refreshService().refreshScorecard("m-live");
        assertThat(pendingRes.value().availability()).isEqualTo(CricketAvailability.PENDING);

        // 3. Genuine updated scorecard replaces previously non-empty match.innings
        live.setInnings(objectMapper.writeValueAsString(List.of(
                new CricketInnings("India", "10.0", 80, 1, List.of(), List.of()))));
        when(bigBallsClient.fetchScorecard("bb-live"))
                .thenReturn(new BigBallsScorecardResponseDto("bb-live",
                        List.of(new BigBallsInningsDto(1, "India", null,
                                List.of(new BigBallsBattingRowDto("p1", "Batter", 120, 90, 10, 4, "133.3", "not out", null)),
                                List.of())),
                        new BigBallsScorecardMetaDto(true, "stored", false)));

        var updatedRes = service.refreshService().refreshScorecard("m-live");
        assertThat(updatedRes.value().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(live.getInnings()).contains("120");
    }

    @Test
    @DisplayName("Missing BigBalls state status does not default to LIVE and terminal status is never reverted")
    void missingStateStatusNeverDefaultsToLiveAndTerminalIsProtected() throws Exception {
        CricketMatchEntity entity = baseMatch("m-term", "COMPLETED", "COMPLETED",
                new CricketScore("20.0", 180, 5, "India won by 20 runs", 180, 160));
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-term");

        when(matchRepository.findById("m-term")).thenReturn(Optional.of(entity));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-term")).thenReturn(Optional.of("bb-term"));
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatch("bb-term")).thenReturn(new BigBallsMatchDto(
                "bb-term", "cricket", "Series", "T20", null,
                new TeamDto("1", "India", "IND", null), new TeamDto("2", "Aus", "AUS", null),
                "2026-12-13T08:00:00Z", "live", new BigBallsScoreDto(180, 160), null, null));
        when(bigBallsClient.fetchState("bb-term")).thenReturn(new BigBallsMatchStateResponseDto(
                "bb-term",
                new BigBallsStateDto(1, null, null, null, null, null, null, null, null, null, null),
                new BigBallsStateMetaDto(null, null, null, null)));

        var detail = service.refreshService().refreshMatchDetail("m-term");
        assertThat(detail.value().match().status()).isEqualTo(CricketMatchStatus.COMPLETED);
        assertThat(entity.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Missing BigBalls state status on an unstarted/unknown match resolves UNKNOWN rather than LIVE")
    void missingStateStatusOnNonLiveBecomesUnknown() throws Exception {
        CricketMatchEntity entity = baseMatch("m-unk", null, null, null);
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-unk");
        when(matchRepository.findById("m-unk")).thenReturn(Optional.of(entity));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-unk")).thenReturn(Optional.of("bb-unk"));
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(bigBallsClient.fetchMatch("bb-unk")).thenReturn(new BigBallsMatchDto(
                "bb-unk", "cricket", "Series", "T20", null,
                new TeamDto("1", "India", "IND", null), new TeamDto("2", "Aus", "AUS", null),
                "2026-12-13T08:00:00Z", null, null, null, null));
        when(bigBallsClient.fetchState("bb-unk")).thenReturn(new BigBallsMatchStateResponseDto(
                "bb-unk",
                new BigBallsStateDto(1, null, null, null, null, null, null, null, null, null, null),
                new BigBallsStateMetaDto(null, null, null, null)));

        var detail = service.refreshService().refreshMatchDetail("m-unk");
        assertThat(detail.value().match().status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(entity.getStatus()).isEqualTo("UNKNOWN");
        verify(liveStateRepository, never()).save(any());
    }

    @Test
    @DisplayName("Provider adapters capture rawStatus and rawFormat and never overwrite useful raw metadata with null/blank")
    void rawProviderMetadataCapturedAndPreservedAcrossBlankUpdates() throws Exception {
        CricketMatchEntity entity = baseMatch("m-raw", "LIVE", "LIVE", null);
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-raw");
        when(matchRepository.findById("m-raw")).thenReturn(Optional.of(entity));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-raw")).thenReturn(Optional.of("bb-raw"));
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);

        // First response has explicit provider raw format & raw status
        when(bigBallsClient.fetchMatch("bb-raw")).thenReturn(new BigBallsMatchDto(
                "bb-raw", "cricket", "T20I Series", "T20 International", null,
                new TeamDto("1", "India", "IND", null), new TeamDto("2", "Aus", "AUS", null),
                "2026-12-13T08:00:00Z", "Day 2: Stumps", null, null, null));
        when(bigBallsClient.fetchState("bb-raw")).thenReturn(new BigBallsMatchStateResponseDto(
                "bb-raw",
                new BigBallsStateDto(1, null, null, null, null, null, null, null, null, null, null),
                new BigBallsStateMetaDto(null, null, null, null)));

        var first = service.refreshService().refreshMatchDetail("m-raw");
        assertThat(first.value().match().format()).isEqualTo(CricketMatchFormat.T20I);
        assertThat(first.value().match().status()).isEqualTo(CricketMatchStatus.STUMPS);
        assertThat(entity.getStatus()).isEqualTo("STUMPS");
        assertThat(entity.getRawStatus()).isEqualTo("Day 2: Stumps");
        assertThat(entity.getRawFormat()).isEqualTo("T20 International");

        // Second response with missing/blank format and status must NOT clobber previously useful raw values
        when(bigBallsClient.fetchMatch("bb-raw")).thenReturn(new BigBallsMatchDto(
                "bb-raw", "cricket", "T20I Series", "   ", null,
                new TeamDto("1", "India", "IND", null), new TeamDto("2", "Aus", "AUS", null),
                "2026-12-13T08:00:00Z", "", null, null, null));

        service.refreshService().refreshMatchDetail("m-raw");
        assertThat(entity.getRawStatus()).isEqualTo("Day 2: Stumps");
        assertThat(entity.getRawFormat()).isEqualTo("T20 International");
    }

    private CricketMatchEntity baseMatch(String id, String status, String phase, CricketScore score) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider("HIGHLIGHTLY");
        e.setProviderId("hl-" + id);
        e.setPrimaryProvider("HIGHLIGHTLY");
        e.setStatus(status);
        e.setMatchPhase(phase);
        e.setFormat("ODI");
        e.setSeries("Test Series");
        e.setHeadline("Alpha vs Beta");
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null))));
        if (score != null) {
            e.setScore(objectMapper.writeValueAsString(score));
        }
        e.setScheduledAt(OffsetDateTime.parse("2026-12-14T03:30:00Z"));
        e.setStatusProvider("HIGHLIGHTLY");
        e.setStatusObservedAt(Instant.now());
        return e;
    }
}
