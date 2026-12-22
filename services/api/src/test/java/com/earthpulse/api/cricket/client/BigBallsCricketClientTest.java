package com.earthpulse.api.cricket.client;

import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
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

class BigBallsCricketClientTest {

    private ProviderTestServer server;
    private CricketProviderProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        server = new ProviderTestServer();
        properties = new CricketProviderProperties();
        properties.setBigBallsApiKey("test-bigballs-key-not-real");
        properties.setBigBallsBaseUrl(server.baseUrl());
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
    @DisplayName("Parses a matches list and sends the Bearer auth header without exposing it")
    void parsesMatchesAndAuthenticates() {
        server.enqueue(200, """
                {"data":[
                  {"id":"test-match-1","sport":"cricket","league":"Test ODI Series","format":"ODI",
                   "home":{"id":"team-a","name":"Alpha","short_name":"ALP"},
                   "away":{"id":"team-b","name":"Beta","short_name":"BET"},
                   "kickoff_utc":"2026-12-13T08:30:00.000Z","status":"scheduled","score":null,
                   "linescore":{"home":[],"away":[]}}
                ]}
                """);

        List<BigBallsMatchDto> matches = client(1500).fetchMatches(5);

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).id()).isEqualTo("test-match-1");
        assertThat(matches.get(0).league()).isEqualTo("Test ODI Series");
        assertThat(matches.get(0).format()).isEqualTo("ODI");
        assertThat(matches.get(0).home().name()).isEqualTo("Alpha");
        assertThat(matches.get(0).home().shortName()).isEqualTo("ALP");
        assertThat(matches.get(0).status()).isEqualTo("scheduled");
        assertThat(server.lastAuthorization()).isEqualTo("Bearer test-bigballs-key-not-real");
        assertThat(server.lastPath()).isEqualTo("/v1/cricket/matches");
        assertThat(server.lastQuery()).contains("limit=5");
    }

    @Test
    @DisplayName("Parses the bulk live scores endpoint including metadata")
    void parsesBulkLiveScores() {
        server.enqueue(200, """
                {"data":{"live":[
                  {"match_id":"test-match-1","home":0,"away":12,"status":"live",
                   "updated_at":"2026-12-13T08:50:14.015Z"}
                ],"meta":{"source":"stored","via":"api","confidence":1,
                  "fetchedAt":"2026-12-13T08:50:15Z","ttlSeconds":0}}}
                """);

        BigBallsScoresResponseDto response = client(1500).fetchLiveScores(50);

        assertThat(response.live()).hasSize(1);
        assertThat(response.finished()).isEmpty();
        assertThat(response.live().get(0).matchId()).isEqualTo("test-match-1");
        assertThat(response.live().get(0).home()).isZero();
        assertThat(response.live().get(0).away()).isEqualTo(12);
        assertThat(response.meta().source()).isEqualTo("stored");
        assertThat(response.meta().ttlSeconds()).isZero();
        assertThat(server.lastPath()).isEqualTo("/v1/scores");
        assertThat(server.lastQuery()).contains("sport=cricket", "status=live");
    }

    @Test
    @DisplayName("Parses a scorecard and its availability flag")
    void parsesScorecardAvailability() {
        server.enqueue(200, """
                {"data":{"match_id":"test-match-1","innings":[
                  {"innings_number":1,"team_name":"Alpha",
                   "batting":[{"player_name":"A Player","runs":25,"balls":23,
                     "strike_rate":"108.70","dismissal_type":"bowled"}],
                   "bowling":[{"player_name":"B Bowler","overs":"10.0","maidens":1,
                     "runs":42,"wickets":1,"economy":"4.20"}]}
                ],"meta":{"available":true,"source":"stored","cached":false}}}
                """);

        BigBallsScorecardResponseDto scorecard = client(1500).fetchScorecard("test-match-1");

        assertThat(scorecard.matchId()).isEqualTo("test-match-1");
        assertThat(scorecard.meta().available()).isTrue();
        assertThat(scorecard.innings()).hasSize(1);
        assertThat(scorecard.innings().get(0).batting().get(0).playerName()).isEqualTo("A Player");
        assertThat(scorecard.innings().get(0).bowling().get(0).wickets()).isEqualTo(1);
        assertThat(server.lastPath()).isEqualTo("/v1/cricket/matches/test-match-1/scorecard");
    }

    @Test
    @DisplayName("Keeps the sibling-envelope availability flag so an unavailable scorecard is not treated as available")
    void parsesEnvelopeLevelScorecardAvailability() {
        // Real provider envelope: `meta` is a sibling of `data`, carrying the
        // availability flag. It must not be dropped while unwrapping `data`.
        server.enqueue(200, """
                {"data":{"match_id":"test-match-1","innings":[]},
                 "meta":{"available":false,"source":"stored","cached":false}}
                """);

        BigBallsScorecardResponseDto scorecard = client(1500).fetchScorecard("test-match-1");

        assertThat(scorecard.matchId()).isEqualTo("test-match-1");
        assertThat(scorecard.meta()).isNotNull();
        assertThat(scorecard.meta().available()).isFalse();
        assertThat(scorecard.innings()).isEmpty();
    }

    @Test
    @DisplayName("Parses live state with the provider recorded_at timestamp")
    void parsesLiveStateWithRecordedAt() {
        server.enqueue(200, """
                {"data":{"match_id":"test-match-1","state":{
                  "innings_number":1,"batting_team":{"id":"team-a","name":"Alpha"},
                  "overs_bowled":2.3,"runs_scored":12,"wickets_fallen":1,
                  "current_run_rate":5.22,"target":null,"required_run_rate":null,
                  "dls_target":null,"result_method":null,
                  "recorded_at":"2026-12-13T08:50:14.015Z"},
                  "meta":{"source":"stored","cached":false,"live":true,"match_status":"live"}}}
                """);

        BigBallsMatchStateResponseDto state = client(1500).fetchState("test-match-1");

        assertThat(state.matchId()).isEqualTo("test-match-1");
        assertThat(state.state()).isNotNull();
        assertThat(state.state().inningsNumber()).isEqualTo(1);
        assertThat(state.state().oversBowled()).isEqualByComparingTo("2.3");
        assertThat(state.state().runsScored()).isEqualTo(12);
        assertThat(state.state().wicketsFallen()).isEqualTo(1);
        assertThat(state.state().recordedAt()).isEqualTo("2026-12-13T08:50:14.015Z");
        assertThat(state.meta().matchStatus()).isEqualTo("live");
    }

    @Test
    @DisplayName("Tolerates missing optional match fields")
    void toleratesMissingOptionalFields() {
        server.enqueue(200, "{\"data\":[{\"id\":\"test-match-2\",\"status\":\"scheduled\"}]}");

        List<BigBallsMatchDto> matches = client(1500).fetchMatches(1);

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).id()).isEqualTo("test-match-2");
        assertThat(matches.get(0).home()).isNull();
        assertThat(matches.get(0).score()).isNull();
        assertThat(matches.get(0).kickoffUtc()).isNull();
    }

    @Test
    @DisplayName("Translates 401, 403, 429 and 5xx responses into typed provider errors")
    void translatesHttpErrors() {
        server.enqueue(401, "{\"error\":\"unauthorized\"}");
        server.enqueue(403, "{\"error\":\"forbidden\"}");
        server.enqueue(429, "{\"error\":\"rate limited\"}");
        server.enqueue(500, "{\"error\":\"server error\"}");

        BigBallsCricketClient client = client(1500);
        assertThatThrownBy(() -> client.fetchMatch("m")).isInstanceOfSatisfying(
                CricketProviderException.class, ex -> assertThat(ex.getHttpStatus()).isEqualTo(401));
        assertThatThrownBy(() -> client.fetchMatch("m")).isInstanceOfSatisfying(
                CricketProviderException.class, ex -> assertThat(ex.getHttpStatus()).isEqualTo(403));
        assertThatThrownBy(() -> client.fetchMatch("m")).isInstanceOfSatisfying(
                CricketProviderException.class, ex -> assertThat(ex.getHttpStatus()).isEqualTo(429));
        assertThatThrownBy(() -> client.fetchMatch("m")).isInstanceOfSatisfying(
                CricketProviderException.class, ex -> assertThat(ex.getHttpStatus()).isEqualTo(500));
    }

    @Test
    @DisplayName("Rejects malformed JSON with a sanitized error")
    void rejectsMalformedJson() {
        server.enqueue(200, "{not-json");

        assertThatThrownBy(() -> client(1500).fetchMatches(5))
                .isInstanceOf(CricketProviderException.class)
                .hasMessageContaining("malformed")
                .hasMessageNotContaining("test-bigballs-key-not-real");
    }

    @Test
    @DisplayName("Read timeout is bounded and reported as a provider failure")
    void timesOutBounded() {
        server.enqueue(200, "{\"data\":[]}", 1500);

        long started = System.currentTimeMillis();
        assertThatThrownBy(() -> client(200).fetchMatches(5))
                .isInstanceOf(CricketProviderException.class)
                .hasMessageContaining("request failed");
        assertThat(System.currentTimeMillis() - started).isLessThan(1400);
    }

    @Test
    @DisplayName("A missing key produces a clear configuration error without a secret value")
    void missingKeyFailsClearly() {
        properties.setBigBallsApiKey("");

        assertThatThrownBy(() -> client(1500).fetchMatches(5))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BIGBALLS_API_KEY")
                .hasMessageNotContaining("Bearer");
    }

    @Test
    @DisplayName("Supports verified date and series parameters without unsupported filters")
    void supportsVerifiedDateAndSeriesFilters() {
        server.enqueue(200, "{\"data\":[]}");
        List<BigBallsMatchDto> byDate = client(1500).fetchMatchesByDate("2026-12-14", 25);
        assertThat(byDate).isEmpty();
        assertThat(server.lastPath()).isEqualTo("/v1/cricket/matches");
        assertThat(server.lastQuery()).contains("date=2026-12-14", "limit=25");
        assertThat(server.lastQuery()).doesNotContain("status=", "offset=");

        server.enqueue(200, "{\"data\":[]}");
        List<BigBallsMatchDto> bySeries = client(1500).fetchMatchesBySeries("T20I Cricket", 20);
        assertThat(bySeries).isEmpty();
        assertThat(server.lastQuery()).contains("series=", "limit=20");
    }

    @Test
    void parsesNestedScoresValueEnvelopeForLiveAndFinishedScores() {
        server.enqueue(200, """
                {
                  "data": {
                    "scores": {
                      "value": [
                        {
                          "match_id": "1823d2e2-e7f7-43ea-a272-9cb03d47f21f",
                          "home": 126,
                          "away": 3,
                          "status": "live",
                          "updated_at": "2026-12-22T06:16:35.213Z"
                        }
                      ],
                      "source": "stored",
                      "via": "api",
                      "confidence": 1,
                      "fetchedAt": "2026-12-22T06:16:53.612Z",
                      "ttlSeconds": 0
                    }
                  },
                  "meta": { "source": "stored", "cached": false },
                  "error": null
                }
                """);
        var liveScores = client(1500).fetchLiveScores(50);
        assertThat(liveScores.live()).hasSize(1);
        assertThat(liveScores.live().get(0).matchId()).isEqualTo("1823d2e2-e7f7-43ea-a272-9cb03d47f21f");
        assertThat(liveScores.live().get(0).status()).isEqualTo("live");
        assertThat(liveScores.live().get(0).updatedAt()).isEqualTo("2026-12-22T06:16:35.213Z");

        server.enqueue(200, """
                {
                  "data": {
                    "scores": {
                      "value": [
                        {
                          "match_id": "fin-1",
                          "home": 180,
                          "away": 175,
                          "status": "finished",
                          "updated_at": "2026-12-22T06:10:00.000Z"
                        }
                      ]
                    }
                  }
                }
                """);
        var finishedScores = client(1500).fetchFinishedScores(50);
        assertThat(finishedScores.finished()).hasSize(1);
        assertThat(finishedScores.finished().get(0).matchId()).isEqualTo("fin-1");
        assertThat(finishedScores.finished().get(0).updatedAt()).isEqualTo("2026-12-22T06:10:00.000Z");
    }

    @Test
    void throwsProviderExceptionWhenScoresEnvelopeLacksValidScoresArray() {
        server.enqueue(200, """
                {
                  "data": {
                    "unexpected": []
                  },
                  "meta": { "source": "stored" }
                }
                """);
        assertThatThrownBy(() -> client(1500).fetchLiveScores(50))
                .isInstanceOf(CricketProviderException.class)
                .hasMessageContaining("valid scores array");
    }

    @Test
    void routesFinishedItemsInLiveScoresEnvelopeToFinishedList() {
        server.enqueue(200, """
                {
                  "data": {
                    "scores": {
                      "value": [
                        { "match_id": "m-live", "home": 100, "away": 2, "status": "live", "updated_at": "2026-12-22T06:16:35.213Z" },
                        { "match_id": "m-done", "home": 180, "away": 175, "status": "finished", "updated_at": "2026-12-22T06:15:00.000Z" }
                      ]
                    }
                  }
                }
                """);
        var resp = client(1500).fetchLiveScores(50);
        assertThat(resp.live()).extracting(item -> item.matchId()).containsExactly("m-live");
        assertThat(resp.finished()).extracting(item -> item.matchId()).containsExactly("m-done");
    }

    private BigBallsCricketClient client(int readTimeoutMs) {
        return new BigBallsCricketClient(properties, objectMapper,
                CricketHttpClients.create(1000, readTimeoutMs), server.baseUrl());
    }
}
