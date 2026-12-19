package com.earthpulse.api.cricket.controller;

import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketBattingEntry;
import com.earthpulse.api.cricket.model.CricketBowlingEntry;
import com.earthpulse.api.cricket.model.CricketCompetition;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScoreState;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketSeries;
import com.earthpulse.api.cricket.model.CricketSeriesStatus;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.model.CricketSquad;
import com.earthpulse.api.cricket.model.CricketSquadPlayer;
import com.earthpulse.api.cricket.model.CricketSquadTeam;
import com.earthpulse.api.cricket.model.PlayerStat;
import com.earthpulse.api.cricket.model.PlayerSummary;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.model.TeamStanding;
import com.earthpulse.api.cricket.model.CricketPagination;
import com.earthpulse.api.cricket.service.CricketHighlightlySquadService;
import com.earthpulse.api.cricket.service.CricketMatchReadService;
import com.earthpulse.api.cricket.service.CricketPlayerReadService;
import com.earthpulse.api.cricket.service.CricketScorecardService;
import com.earthpulse.api.cricket.service.CricketSeriesReadService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CricketControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CricketMatchReadService matchReadService;

    @MockBean
    private CricketScorecardService scorecardService;

    @MockBean
    private CricketSeriesReadService seriesReadService;

    @MockBean
    private CricketPlayerReadService playerReadService;

    @MockBean
    private CricketHighlightlySquadService squadService;

    @Test
    @DisplayName("GET /api/v1/cricket/matches/{id}/squads returns the persisted squad without claiming a confirmed XI")
    void returnsMatchSquads() throws Exception {
        CricketSquad squad = new CricketSquad(
                List.of(new CricketSquadTeam(
                        "Royal Challengers Bangalore", "RCB", null, "11759092",
                        List.of(new CricketSquadPlayer(
                                "Virat Kohli", "canonical-1", "hl-1",
                                List.of("captain"), List.of("rhb"), List.of(),
                                Boolean.TRUE, null, null, false)),
                        CricketSquad.SOURCE_MATCH_SQUAD)),
                CricketProvider.HIGHLIGHTLY.name(),
                CricketSquad.SOURCE_MATCH_SQUAD,
                CricketSquad.AVAILABILITY_AVAILABLE,
                false,
                "Match squad published by Highlightly. The provider does not split the list into a confirmed playing XI and a bench.",
                Instant.parse("2026-12-18T10:00:00Z"));
        given(squadService.getSquads("match-1"))
                .willReturn(new CricketResponse<>(squad, CricketDataStatus.ok(Instant.now())));

        mockMvc.perform(get("/api/v1/cricket/matches/match-1/squads")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source", is("MATCH_SQUAD")))
                .andExpect(jsonPath("$.data.confirmedPlayingXi", is(false)))
                .andExpect(jsonPath("$.data.teams[0].name", is("Royal Challengers Bangalore")))
                .andExpect(jsonPath("$.data.teams[0].lineupStatus", is("MATCH_SQUAD")))
                .andExpect(jsonPath("$.data.teams[0].players[0].name", is("Virat Kohli")))
                .andExpect(jsonPath("$.data.teams[0].players[0].captain", is(true)))
                .andExpect(jsonPath("$.data.teams[0].players[0].confirmedXi", is(false)))
                .andExpect(jsonPath("$.data.teams[0].players[0].imageUrl").doesNotExist());

        verify(squadService).getSquads("match-1");
    }

    @Test
    @DisplayName("GET /api/v1/cricket/matches returns the unified match envelope")
    void returnsMatches() throws Exception {
        given(matchReadService.getMatches(eq(CricketMatchStatus.LIVE), eq(5),
                any(CricketMatchFilter.class)))
                .willReturn(new CricketResponse<>(List.of(sampleMatch()),
                        CricketDataStatus.ok(Instant.parse("2026-12-13T08:00:00Z")),
                        CricketPagination.of(0, 5, 1)));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "LIVE")
                        .param("limit", "5")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id", is("match-1")))
                .andExpect(jsonPath("$.data[0].headline", is("Alpha vs Beta")))
                .andExpect(jsonPath("$.data[0].format", is("ODI")))
                .andExpect(jsonPath("$.data[0].status", is("LIVE")))
                .andExpect(jsonPath("$.data[0].matchPhase", is("LIVE")))
                .andExpect(jsonPath("$.data[0].teams[0].name", is("Alpha")))
                .andExpect(jsonPath("$.data[0].score.total", is(120)))
                .andExpect(jsonPath("$.data[0].primaryProvider", is("BIGBALLS")))
                .andExpect(jsonPath("$.dataStatus.degraded", is(false)))
                .andExpect(jsonPath("$.dataStatus.stale", is(false)))
                .andExpect(jsonPath("$.pagination.totalItems", is(1)));

        verify(matchReadService).getMatches(eq(CricketMatchStatus.LIVE), eq(5),
                any(CricketMatchFilter.class));
    }

    @Test
    @DisplayName("GET /api/v1/cricket/matches forwards additive discovery and Phase 4 server-side filters")
    void forwardsDiscoveryFilters() throws Exception {
        given(matchReadService.getMatches(eq(CricketMatchStatus.SCHEDULED), eq(10),
                any(CricketMatchFilter.class)))
                .willReturn(new CricketResponse<>(List.of(sampleMatch()),
                        CricketDataStatus.ok(Instant.parse("2026-12-13T08:00:00Z"))));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("limit", "10")
                        .param("format", "ODI")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-31")
                        .param("series", "Test ODI Series")
                        .param("q", "Alpha"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id", is("match-1")));

        verify(matchReadService).getMatches(eq(CricketMatchStatus.SCHEDULED), eq(10),
                eq(new CricketMatchFilter(CricketMatchFormat.ODI, LocalDate.parse("2026-12-01"),
                        LocalDate.parse("2026-12-31"), "Test ODI Series", "Alpha")));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("indiaOnly", "true")
                        .param("category", "WOMENS")
                        .param("scope", "INTERNATIONAL")
                        .param("team", "India Women")
                        .param("tz", "Asia/Kolkata")
                        .param("page", "2")
                        .param("limit", "15"))
                .andExpect(status().isOk());

        verify(matchReadService).getMatchesForStatuses(org.mockito.ArgumentMatchers.<List<CricketMatchStatus>>any(), eq(15),
                eq(new CricketMatchFilter(null, null, null, null, null,
                        "India Women", "WOMENS", true, "INTERNATIONAL", "Asia/Kolkata", 2)));
    }

    @Test
    @DisplayName("GET /api/v1/cricket/matches/{id} returns match detail with live state")
    void returnsMatchDetail() throws Exception {
        CricketScoreState state = new CricketScoreState("1", 120, 4, "12.3", "5.50",
                null, null, CricketMatchStatus.LIVE, CricketProvider.BIGBALLS,
                Instant.parse("2026-12-13T07:59:00Z"),
                Instant.parse("2026-12-13T08:00:00Z"),
                Instant.parse("2026-12-13T08:00:00Z"),
                CricketAvailability.AVAILABLE);
        given(matchReadService.getMatch("match-1"))
                .willReturn(new CricketResponse<>(new CricketMatchDetail(sampleMatch(), List.of(state)),
                        CricketDataStatus.ok(Instant.parse("2026-12-13T08:00:00Z"))));

        mockMvc.perform(get("/api/v1/cricket/matches/match-1").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.match.id", is("match-1")))
                .andExpect(jsonPath("$.data.liveState[0].inningsId", is("1")))
                .andExpect(jsonPath("$.data.liveState[0].runs", is(120)))
                .andExpect(jsonPath("$.data.liveState[0].provider", is("BIGBALLS")))
                .andExpect(jsonPath("$.data.liveState[0].providerRecordedAt", is("2026-12-13T07:59:00Z")));
    }

    @Test
    @DisplayName("GET /api/v1/cricket/matches/{id}/scorecard exposes availability")
    void returnsScorecard() throws Exception {
        CricketInnings innings = new CricketInnings("Alpha", null, 120, 4,
                List.of(new CricketBattingEntry("A. Batter", 54, 40, "135.00", 5, 2,
                        "caught · B. Bowler")),
                List.of(new CricketBowlingEntry("B. Bowler", "8.2", 1, 42, 3, "5.04", 2, 1)));
        given(scorecardService.getScorecard("match-1"))
                .willReturn(new CricketResponse<>(new CricketScorecard("match-1",
                        CricketAvailability.AVAILABLE, List.of(innings)),
                        CricketDataStatus.ok(Instant.parse("2026-12-13T08:00:00Z"))));

        mockMvc.perform(get("/api/v1/cricket/matches/match-1/scorecard").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matchId", is("match-1")))
                .andExpect(jsonPath("$.data.availability", is("AVAILABLE")))
                .andExpect(jsonPath("$.data.innings[0].teamName", is("Alpha")))
                .andExpect(jsonPath("$.data.innings[0].batting[0].fours", is(5)))
                .andExpect(jsonPath("$.data.innings[0].batting[0].sixes", is(2)))
                .andExpect(jsonPath("$.data.innings[0].batting[0].dismissal", containsString("caught")))
                .andExpect(jsonPath("$.data.innings[0].bowling[0].economy", is("5.04")))
                .andExpect(jsonPath("$.data.innings[0].bowling[0].wides", is(2)))
                .andExpect(jsonPath("$.data.innings[0].bowling[0].noBalls", is(1)));
    }

    @Test
    @DisplayName("Series, standings and players are exposed under the cricket prefix")
    void returnsSupportingResources() throws Exception {
        given(seriesReadService.getSeries(5))
                .willReturn(new CricketResponse<>(List.of(new CricketSeries("series-1", "Test ODI Series",
                        CricketMatchFormat.ODI, 2026, 10, CricketSeriesStatus.ACTIVE)),
                        CricketDataStatus.ok(Instant.now())));
        given(seriesReadService.getStandings("league-1", 2026))
                .willReturn(new CricketResponse<>(new CricketStanding("league-1", 2026,
                        List.of(new TeamStanding("Alpha", 3, 2, 1, 0, 4, "+1.20"))),
                        CricketDataStatus.ok(Instant.now())));
        given(playerReadService.getPlayer(eq("player-1"), isNull()))
                .willReturn(new CricketResponse<>(new CricketPlayer("player-1", "Test Player", "Alpha",
                        Map.of("career", Map.of("matches", 10)),
                        List.of(new PlayerSummary(2026, List.of(new PlayerStat("runs", 100))))),
                        CricketDataStatus.ok(Instant.now())));
        given(seriesReadService.getCompetitions(10))
                .willReturn(new CricketResponse<>(List.of(new CricketCompetition("series-1",
                        "Test ODI Series", CricketMatchFormat.ODI, 2026, 10, 1, 4, 5)),
                        CricketDataStatus.ok(Instant.now())));

        mockMvc.perform(get("/api/v1/cricket/series").param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].format", is("ODI")))
                .andExpect(jsonPath("$.data[0].status", is("ACTIVE")));

        mockMvc.perform(get("/api/v1/cricket/competitions").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name", is("Test ODI Series")))
                .andExpect(jsonPath("$.data[0].liveCount", is(1)))
                .andExpect(jsonPath("$.data[0].upcomingCount", is(4)))
                .andExpect(jsonPath("$.data[0].completedCount", is(5)));

        mockMvc.perform(get("/api/v1/cricket/standings")
                        .param("leagueId", "league-1").param("season", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.leagueId", is("league-1")))
                .andExpect(jsonPath("$.data.standings[0].teamName", is("Alpha")))
                .andExpect(jsonPath("$.data.standings[0].netRunRate", is("+1.20")));

        mockMvc.perform(get("/api/v1/cricket/players/player-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id", is("player-1")))
                .andExpect(jsonPath("$.data.id", is("player-1")))
                .andExpect(jsonPath("$.data.summary[0].statistics[0].displayName", is("runs")));

        mockMvc.perform(get("/api/v1/cricket/highlights"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Invalid limits are rejected before the service is called")
    void rejectsInvalidLimit() throws Exception {
        mockMvc.perform(get("/api/v1/cricket/matches").param("limit", "0"))
                .andExpect(status().isBadRequest());
    }


    @Test
    @DisplayName("Provider failures and timeouts are sanitized and translated cleanly")
    void sanitizesProviderFailures() throws Exception {
        given(matchReadService.getMatch("boom"))
                .willThrow(new CricketProviderException("provider secret detail", "BIGBALLS", "/v1/cricket", 429));
        given(matchReadService.getMatch("slow"))
                .willThrow(new CricketProviderException("BIGBALLS request failed (timeout)", "BIGBALLS", "/v1/cricket", 504));

        mockMvc.perform(get("/api/v1/cricket/matches/boom"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("CRICKET_PROVIDER_ERROR")))
                .andExpect(jsonPath("$.message", containsString("BIGBALLS")))
                .andExpect(jsonPath("$.message", not(containsString("secret"))));

        mockMvc.perform(get("/api/v1/cricket/matches/slow"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error", is("CRICKET_PROVIDER_ERROR")))
                .andExpect(jsonPath("$.status", is(504)));
    }

    @Test
    @DisplayName("NO_RESULT, STUMPS, and UNAVAILABLE_ON_PROVIDER serialize cleanly on REST endpoints")
    void supportsExpandedNormalizedStatusesAndAvailability() throws Exception {
        CricketMatch noResultMatch = new CricketMatch("match-nr", "Rain Washout",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Aus", "AUS", null)),
                CricketMatchFormat.ODI, "Test ODI Series", "MCG",
                OffsetDateTime.parse("2026-12-13T08:30:00Z"), CricketMatchStatus.NO_RESULT,
                new CricketScore("10.0", 52, 1, "No result", 52, null),
                List.of(), false, CricketProvider.HIGHLIGHTLY, "COMPLETED");
        given(matchReadService.getMatches(eq(CricketMatchStatus.NO_RESULT), eq(10), any(CricketMatchFilter.class)))
                .willReturn(new CricketResponse<>(List.of(noResultMatch), CricketDataStatus.ok(Instant.now())));
        given(scorecardService.getScorecard("match-nr"))
                .willReturn(new CricketResponse<>(
                        new CricketScorecard("match-nr", CricketAvailability.UNAVAILABLE_ON_PROVIDER, List.of()),
                        CricketDataStatus.ok(Instant.now())));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "NO_RESULT")
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status", is("NO_RESULT")));

        mockMvc.perform(get("/api/v1/cricket/matches/match-nr/scorecard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability", is("UNAVAILABLE_ON_PROVIDER")));
    }

    @Test
    @DisplayName("Missing provider configuration is reported clearly as 503")
    void reportsMissingConfiguration() throws Exception {
        given(seriesReadService.getStandings("league-x", 2026))
                .willThrow(new IllegalStateException(
                        "cricket provider HIGHLIGHTLY API key is required: set HIGHLIGHTLY_API_KEY (environment variable)"));

        mockMvc.perform(get("/api/v1/cricket/standings").param("leagueId", "league-x").param("season", "2026"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("CRICKET_PROVIDER_NOT_CONFIGURED")))
                .andExpect(jsonPath("$.message", containsString("HIGHLIGHTLY_API_KEY")));
    }

    private CricketMatch sampleMatch() {
        return new CricketMatch("match-1", "Alpha vs Beta",
                List.of(new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null)),
                CricketMatchFormat.ODI, "Test ODI Series", "Test Ground",
                OffsetDateTime.parse("2026-12-13T08:30:00Z"), CricketMatchStatus.LIVE,
                new CricketScore("12.3", 120, 4, "Alpha need 20 runs", 120, 90),
                List.of(), false, CricketProvider.BIGBALLS, "LIVE");
    }
}
