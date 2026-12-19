package com.earthpulse.api.cricket.controller;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketPhase4ControllerNoSyncProviderTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketCacheService cacheService;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private CricketProviderRegistry registry;
    @MockBean private BigBallsCricketClient bigBallsClient;
    @MockBean private HighlightlyCricketClient highlightlyClient;

    @Test
    @DisplayName("All 9 public GET endpoints respond from DB/cache without blocking on slow or failing providers")
    void allPublicGetsNeverBlockOnSlowOrFailingProviders() throws Exception {
        cacheService.clear();

        when(registry.hasAnyProvider()).thenReturn(true);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bigBallsClient);
        when(registry.highlightly()).thenReturn(highlightlyClient);

        // Simulate 3-second slow provider outage across all upstream provider methods
        lenient().when(bigBallsClient.fetchLiveScores(anyInt())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchMatches(anyInt())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchMatchesByDate(anyString(), anyInt())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchMatch(anyString())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchState(anyString())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchScorecard(anyString())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchSeries(anyInt())).thenAnswer(this::sleepAndFail);
        lenient().when(bigBallsClient.fetchPlayer(anyString())).thenAnswer(this::sleepAndFail);
        lenient().when(highlightlyClient.fetchMatches(anyString(), anyInt(), anyInt())).thenAnswer(this::sleepAndFail);
        lenient().when(highlightlyClient.fetchStandings(anyString(), anyInt())).thenAnswer(this::sleepAndFail);

        // Seed 1 persisted match + scorecard + series + player cleanly inside rolled-back tx
        String matchId = "p4-nosync-match-1";
        CricketMatchEntity match = new CricketMatchEntity();
        match.setId(matchId);
        match.setProvider("BIGBALLS");
        match.setProviderId("bb-nosync-1");
        match.setPrimaryProvider("BIGBALLS");
        match.setStatus("LIVE");
        match.setMatchPhase("LIVE");
        match.setFormat("ODI");
        match.setSeries("Phase 4 Fast Cup");
        match.setHeadline("India vs Australia");
        match.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null))));
        match.setScheduledAt(OffsetDateTime.now().minusHours(1));
        match.setUpdatedAt(Instant.now().minusSeconds(600));
        matchRepository.saveAndFlush(match);

        CricketScorecardEntity card = new CricketScorecardEntity();
        card.setMatchId(matchId);
        card.setAvailability(CricketAvailability.AVAILABLE.name());
        card.setInnings(objectMapper.writeValueAsString(List.of(
                new CricketInnings("India", "10.0", 75, 1, List.of(), List.of()))));
        card.setUpdatedAt(Instant.now());
        scorecardRepository.saveAndFlush(card);

        CricketSeriesEntity series = new CricketSeriesEntity();
        series.setId("p4-series-1");
        series.setName("Phase 4 Fast Cup");
        series.setFormat("ODI");
        series.setSeason(2026);
        series.setMatchCount(3);
        series.setStatus("ACTIVE");
        series.setUpdatedAt(Instant.now().minusSeconds(7200));
        seriesRepository.saveAndFlush(series);

        CricketPlayerEntity player = new CricketPlayerEntity();
        player.setId("p4-player-1");
        player.setName("Virat Test");
        player.setTeam("India");
        player.setProfile(objectMapper.writeValueAsString(Map.of("role", "Batter")));
        player.setSummary(objectMapper.writeValueAsString(List.of()));
        player.setUpdatedAt(Instant.now().minusSeconds(90000));
        playerRepository.saveAndFlush(player);

        List<String> paths = List.of(
                "/api/v1/cricket/matches?limit=10",
                "/api/v1/cricket/live?limit=10",
                "/api/v1/cricket/matches/" + matchId,
                "/api/v1/cricket/matches/" + matchId + "/scorecard",
                "/api/v1/cricket/series?limit=10",
                "/api/v1/cricket/competitions?limit=10",
                "/api/v1/cricket/standings?leagueId=p4-league-1&season=2026",
                "/api/v1/cricket/players/p4-player-1"
        );

        long suiteStartMs = System.currentTimeMillis();
        for (String path : paths) {
            long start = System.currentTimeMillis();
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.dataStatus").exists());
            long elapsed = System.currentTimeMillis() - start;
            assertThat(elapsed)
                    .as("Endpoint %s blocked synchronously instead of returning immediately", path)
                    .isLessThan(1_000L);
        }
        long totalMs = System.currentTimeMillis() - suiteStartMs;
        assertThat(totalMs)
                .as("All 8 endpoints combined must return well under the 3s provider delay")
                .isLessThan(2_500L);
        mockMvc.perform(get("/api/v1/cricket/highlights?limit=10"))
                .andExpect(status().isNotFound());
    }

    private <T> T sleepAndFail(InvocationOnMock invocation) throws InterruptedException {
        Thread.sleep(3_000L);
        throw new RuntimeException("Slow provider outage");
    }
}
