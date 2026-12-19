package com.earthpulse.api.cricket.client;

import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerPageDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerSummaryDto;
import com.earthpulse.api.cricket.dto.HighlightlySquadDto;
import com.earthpulse.api.cricket.dto.HighlightlyStandingGroupDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamPageDto;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.support.ProviderTestServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HighlightlyCricketClientTest {

    private ProviderTestServer server;
    private CricketProviderProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        server = new ProviderTestServer();
        properties = new CricketProviderProperties();
        properties.setHighlightlyApiKey("test-highlightly-key-not-real");
        properties.setHighlightlyBaseUrl(server.baseUrl());
        properties.setConnectTimeoutMs(1000);
        properties.setReadTimeoutMs(1500);
        properties.setMaxConcurrentRequests(2);
        objectMapper = new ObjectMapper();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    @DisplayName("Parses matches with in-play team state and sends the RapidAPI key header")
    void parsesMatchesWithInPlayState() {
        server.enqueue(200, """
                {"data":[{"id":"test-match-9","format":"ODI",
                  "startTime":"2026-12-13T03:15:00.000Z",
                  "league":{"id":"test-league","name":"Test Qualifier"},
                  "homeTeam":{"id":"team-a","name":"Alpha"},
                  "awayTeam":{"id":"team-b","name":"Beta"},
                  "venue":{"id":"venue-1","name":"Test Ground","city":"Test City"},
                  "state":{"teams":{"away":{"score":"58/0","info":"18.3/50 ov, T:188"},
                    "home":{"score":"187","info":"42.5/48 ov"}},
                    "report":"Beta need 130 runs.","description":"In play"}}]}
                """);

        List<HighlightlyMatchDto> matches = client(1500).fetchMatches("2026-12-13", 20, 0);

        assertThat(matches).hasSize(1);
        HighlightlyMatchDto match = matches.get(0);
        assertThat(match.id()).isEqualTo("test-match-9");
        assertThat(match.format()).isEqualTo("ODI");
        assertThat(match.league().name()).isEqualTo("Test Qualifier");
        assertThat(match.homeTeam().name()).isEqualTo("Alpha");
        assertThat(match.awayTeam().name()).isEqualTo("Beta");
        assertThat(match.venue().name()).isEqualTo("Test Ground");
        assertThat(match.state().teams().away().score()).isEqualTo("58/0");
        assertThat(match.state().teams().away().info()).isEqualTo("18.3/50 ov, T:188");
        assertThat(match.state().description()).isEqualTo("In play");
        assertThat(server.lastRapidApiKey()).isEqualTo("test-highlightly-key-not-real");
        assertThat(server.lastPath()).isEqualTo("/matches");
        assertThat(server.lastQuery()).contains("date=2026-12-13", "limit=20", "offset=0");
    }

    @Test
    @DisplayName("Parses standings groups and per-team rows")
    void parsesStandings() {
        server.enqueue(200, """
                {"data":[{"groupName":"Test Group","teams":[
                  {"position":1,"team":{"id":"team-a","name":"Alpha"},
                   "wins":3,"loses":1,"ties":0,"points":6,"netRunRate":"+1.20"},
                  {"position":2,"team":{"id":"team-b","name":"Beta"},
                   "wins":2,"losses":2,"ties":0,"points":4,"netRunRate":"-0.40"}
                ]}]}
                """);

        List<HighlightlyStandingGroupDto> groups = client(1500).fetchStandings("test-league", 2026);

        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).groupName()).isEqualTo("Test Group");
        assertThat(groups.get(0).teams()).hasSize(2);
        assertThat(groups.get(0).teams().get(0).team().name()).isEqualTo("Alpha");
        assertThat(groups.get(0).teams().get(0).points()).isEqualTo(6);
        assertThat(groups.get(0).teams().get(1).loses()).isEqualTo(2);
        assertThat(server.lastPath()).isEqualTo("/standings");
    }

    @Test
    @DisplayName("Tolerates a match payload without optional state or venue fields")
    void toleratesMissingOptionalFields() {
        server.enqueue(200, "{\"data\":[{\"id\":\"test-match-10\"}]}");

        List<HighlightlyMatchDto> matches = client(1500).fetchMatches(null, 1, 0);

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).id()).isEqualTo("test-match-10");
        assertThat(matches.get(0).state()).isNull();
        assertThat(matches.get(0).venue()).isNull();
    }

    @Test
    @DisplayName("Translates a Basic-plan 401 into a typed provider error")
    void translatesUnauthorized() {
        server.enqueue(401, "{\"message\":\"Not available in Basic plan\",\"statusCode\":401}");

        assertThatThrownBy(() -> client(1500).fetchStandings("test-league", 2026))
                .isInstanceOfSatisfying(CricketProviderException.class, ex -> {
                    assertThat(ex.getHttpStatus()).isEqualTo(401);
                    assertThat(ex.getMessage()).doesNotContain("test-highlightly-key-not-real");
                });
    }

    @Test
    @DisplayName("A missing key produces a clear configuration error")
    void missingKeyFailsClearly() {
        properties.setHighlightlyApiKey("");

        assertThatThrownBy(() -> client(1500).fetchStandings("test-league", 2026))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HIGHLIGHTLY_API_KEY");
    }

    @Test
    @DisplayName("Parses Highlightly league catalogue with limit and offset")
    void parsesLeagues() {
        server.enqueue(200, """
                {"data":[{"id":"54638607","name":"ICC Champions Trophy","season":"2026"}]}
                """);

        List<HighlightlyLeagueDto> leagues = client(1500).fetchLeagues(50, 0);

        assertThat(leagues).hasSize(1);
        assertThat(leagues.get(0).id()).isEqualTo("54638607");
        assertThat(leagues.get(0).name()).isEqualTo("ICC Champions Trophy");
        assertThat(server.lastPath()).isEqualTo("/leagues");
        assertThat(server.lastQuery()).contains("limit=50", "offset=0");
    }

    @Test
    @DisplayName("Parses the paginated player directory envelope and sends limit/offset")
    void parsesPlayerDirectoryEnvelope() {
        server.enqueue(200, """
                {"data":[{"id":"hl-player-1","longName":"Virat Kohli","gender":"M",
                  "dateOfBirth":594691200000,
                  "battingStyles":["rhb"],"bowlingStyles":["rm"],
                  "longBattingStyles":["right-hand bat"],"longBowlingStyles":["right-hand bat"],
                  "teams":[{"id":11759092,"abbreviation":"RCB","logo":"https://example.com/rcb.png","isCurrent":true}]}],
                 "pagination":{"totalCount":22450,"offset":1000,"limit":1000},
                 "plan":{"tier":"BASIC","message":"All data available with current plan."}}
                """);

        HighlightlyPlayerPageDto page = client(1500).fetchPlayersPage(1000, 1000, null, null);

        assertThat(page.safeData()).hasSize(1);
        HighlightlyPlayerDto player = page.safeData().get(0);
        assertThat(player.id()).isEqualTo("hl-player-1");
        assertThat(player.longName()).isEqualTo("Virat Kohli");
        assertThat(player.dateOfBirth()).isEqualTo(594691200000L);
        assertThat(player.longBattingStyles()).containsExactly("right-hand bat");
        assertThat(player.teams()).hasSize(1);
        assertThat(player.teams().get(0).abbreviation()).isEqualTo("RCB");
        assertThat(player.teams().get(0).isCurrent()).isTrue();
        assertThat(page.pagination().totalCount()).isEqualTo(22450);
        assertThat(page.pagination().offset()).isEqualTo(1000);
        assertThat(page.plan().tier()).isEqualTo("BASIC");
        assertThat(server.lastPath()).isEqualTo("/players");
        assertThat(server.lastQuery()).contains("limit=1000", "offset=1000");
    }

    @Test
    @DisplayName("Sends the name and teamId filters when the directory is queried")
    void sendsDirectoryFilters() {
        server.enqueue(200, "{\"data\":[],\"pagination\":{\"totalCount\":0,\"offset\":0,\"limit\":5}}");

        client(1500).fetchPlayersPage(5, 0, "Virat Kohli", 11759092L);

        assertThat(server.lastQuery()).contains("name=Virat%20Kohli", "teamId=11759092", "limit=5", "offset=0");
    }

    @Test
    @DisplayName("Parses the player by id array with per-format, per-year career statistics")
    void parsesPlayerDetail() {
        server.enqueue(200, """
                [{"id":"hl-player-1","longName":"Virat Kohli","gender":"M",
                  "dateOfBirth":594691200000,
                  "battingStyles":["rhb"],"bowlingStyles":["rm"],
                  "longBattingStyles":["right-hand bat"],"longBowlingStyles":["right-hand bat"],
                  "summary":[
                    {"format":"ODIs",
                     "batting":[{"year":2016,"statistics":[{"displayName":"Runs","value":175},{"displayName":"Batting Average","value":35.0}]}],
                     "bowling":[],
                     "fielding":[{"year":2016,"statistics":[{"displayName":"Catches","value":12}]}]},
                    {"format":"Tests",
                     "batting":[{"year":2016,"statistics":[{"displayName":"Runs","value":146}]}],
                     "bowling":[],"fielding":[]}]}]
                """);

        HighlightlyPlayerDto player = client(1500).fetchPlayer("hl-player-1");

        assertThat(player.id()).isEqualTo("hl-player-1");
        assertThat(player.summary()).hasSize(2);
        HighlightlyPlayerSummaryDto odis = player.summary().get(0);
        assertThat(odis.format()).isEqualTo("ODIs");
        assertThat(odis.batting()).hasSize(1);
        assertThat(odis.batting().get(0).year()).isEqualTo(2016);
        assertThat(odis.batting().get(0).statistics()).hasSize(2);
        assertThat(odis.batting().get(0).statistics().get(0).displayName()).isEqualTo("Runs");
        assertThat(odis.batting().get(0).statistics().get(0).value()).isEqualTo(175);
        assertThat(odis.bowling()).isEmpty();
        assertThat(odis.fielding()).hasSize(1);
        assertThat(player.summary().get(1).format()).isEqualTo("Tests");
        assertThat(server.lastPath()).isEqualTo("/players/hl-player-1");
    }

    @Test
    @DisplayName("Parses the match squad with roles and styles")
    void parsesMatchSquad() {
        server.enqueue(200, """
                {"id":"hl-match-9","format":"T20",
                 "homeTeam":{"id":"11759092","name":"Royal Challengers Bangalore","abbreviation":"RCB","logo":"https://example.com/rcb.png"},
                 "awayTeam":{"id":"11759093","name":"Mumbai Indians","abbreviation":"MI","logo":"https://example.com/mi.png"},
                 "squad":[{"team":{"id":"11759092","name":"Royal Challengers Bangalore","abbreviation":"RCB","logo":"https://example.com/rcb.png"},
                   "players":[{"name":"Virat Kohli","battingStyles":["rhb"],"bowlingStyles":["rm"],"roles":["captain","top-order batter"]},
                              {"name":"Player One","battingStyles":["lhb"],"bowlingStyles":[],"roles":["wicketkeeper"]}]}]}
                """);

        HighlightlyMatchDto match = client(1500).fetchMatch("hl-match-9");

        assertThat(match.squad()).hasSize(1);
        HighlightlySquadDto squad = match.squad().get(0);
        assertThat(squad.team().abbreviation()).isEqualTo("RCB");
        assertThat(squad.players()).hasSize(2);
        assertThat(squad.players().get(0).name()).isEqualTo("Virat Kohli");
        assertThat(squad.players().get(0).roles()).containsExactly("captain", "top-order batter");
        assertThat(squad.players().get(1).roles()).containsExactly("wicketkeeper");
    }

    @Test
    @DisplayName("An unknown player id is reported as not found")
    void translatesUnknownPlayer() {
        server.enqueue(404, "{\"message\":\"Not found\",\"statusCode\":404}");

        assertThatThrownBy(() -> client(1500).fetchPlayer("missing-player"))
                .isInstanceOfSatisfying(CricketProviderException.class, ex ->
                        assertThat(ex.getHttpStatus()).isEqualTo(404));
    }

    @Test
    @DisplayName("Parses the team directory page used to resolve team ids")
    void parsesTeamDirectory() {
        server.enqueue(200, """
                {"data":[{"id":"177","logo":"https://example.com/eng.png","name":"England","abbreviation":"ENG"}],
                 "pagination":{"totalCount":2937,"offset":0,"limit":25},
                 "plan":{"tier":"BASIC","message":"All data available with current plan."}}
                """);

        HighlightlyTeamPageDto page = client(1500).fetchTeamsPage(25, 0, "England", null);

        assertThat(page.safeData()).hasSize(1);
        assertThat(page.safeData().get(0).id()).isEqualTo("177");
        assertThat(page.safeData().get(0).abbreviation()).isEqualTo("ENG");
        assertThat(page.pagination().totalCount()).isEqualTo(2937);
        assertThat(server.lastPath()).isEqualTo("/teams");
    }

    private HighlightlyCricketClient client(int readTimeoutMs) {
        return new HighlightlyCricketClient(properties, objectMapper,
                CricketHttpClients.create(1000, readTimeoutMs), server.baseUrl());
    }
}
