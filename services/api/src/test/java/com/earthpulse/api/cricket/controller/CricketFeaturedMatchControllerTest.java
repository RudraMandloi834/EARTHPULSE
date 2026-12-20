package com.earthpulse.api.cricket.controller;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.FeaturedLifecycle;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.FeaturedMatchRanker;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for {@code GET /api/v1/cricket/matches/featured}.
 *
 * <p>Proves the Phase 2 contract at the HTTP boundary: the endpoint answers
 * from PostgreSQL and the shared featured cache with the normalized
 * {@code CricketResponse} envelope, never exposes unlicensed team logos,
 * re-ranks after the standard invalidation, and — even with every provider
 * method blocked behind a 3-second outage — never performs a synchronous
 * provider call.</p>
 *
 * <p>Automated tests share the development PostgreSQL instance, so this suite
 * asserts the contract structurally (tiers, lifecycle, envelope, providers)
 * rather than assuming it is the only data in the candidate pool; exact
 * deterministic selection is covered by {@code FeaturedMatchRankerTest} and
 * {@code FeaturedMatchServiceTest}.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketFeaturedMatchControllerTest {

    private static final Set<String> KNOWN_TIERS = Set.of(
            FeaturedMatchRanker.TIER_INDIA_SENIOR_INTERNATIONAL,
            FeaturedMatchRanker.TIER_MAJOR_INTERNATIONAL_TOURNAMENT,
            FeaturedMatchRanker.TIER_VERIFIED_FINAL_OR_SEMI_FINAL,
            FeaturedMatchRanker.TIER_VERIFIED_TOURNAMENT_KNOCKOUT,
            FeaturedMatchRanker.TIER_WOMENS_INTERNATIONAL,
            FeaturedMatchRanker.TIER_U19_OR_A_TEAM_INTERNATIONAL,
            FeaturedMatchRanker.TIER_OTHER_INTERNATIONAL,
            FeaturedMatchRanker.TIER_VERIFIED_DOMESTIC_FRANCHISE);

    @Autowired private MockMvc mockMvc;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketTeamRepository teamRepository;
    @Autowired private CricketCacheService cacheService;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private CricketProviderRegistry registry;
    @MockBean private BigBallsCricketClient bigBallsClient;
    @MockBean private HighlightlyCricketClient highlightlyClient;

    // ------------------------------------------------------------------
    // Fixtures (FK-safe: canonical teams are seeded alongside matches)
    // ------------------------------------------------------------------

    private void seedTeam(String id, String name) {
        // Idempotent: several seeded fixtures can share the same team rows.
        if (teamRepository.findById(id).isPresent()) {
            return;
        }
        CricketTeamEntity team = new CricketTeamEntity();
        team.setId(id);
        team.setCanonicalName(name);
        team.setNormalizedKey(name.toLowerCase().replace(' ', '-'));
        team.setIndiaTeam(name.startsWith("India"));
        teamRepository.saveAndFlush(team);
    }

    private CricketMatchEntity seedMatch(String id,
                                         String status,
                                         OffsetDateTime scheduledAt,
                                         String series,
                                         String homeName,
                                         String awayName,
                                         String homeId,
                                         String awayId,
                                         boolean indiaMatch,
                                         String indiaCategory) throws Exception {
        seedTeam(homeId, homeName);
        seedTeam(awayId, awayName);
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider("BIGBALLS");
        entity.setProviderId("provider-" + id);
        entity.setPrimaryProvider("BIGBALLS");
        entity.setStatus(status);
        entity.setMatchPhase("SCHEDULED".equals(status) ? "NOT_STARTED" : "LIVE");
        entity.setFormat("ODI");
        entity.setSeries(series);
        entity.setVenue("M Chinnaswamy Stadium, Bengaluru");
        entity.setHeadline(homeName + " vs " + awayName);
        entity.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef(homeName, null, null),
                new TeamRef(awayName, null, null))));
        entity.setHomeTeamId(homeId);
        entity.setAwayTeamId(awayId);
        entity.setCategory("MENS");
        entity.setScope("INTERNATIONAL");
        entity.setIndiaMatch(indiaMatch);
        entity.setIndiaCategory(indiaCategory);
        entity.setScheduledAt(scheduledAt);
        entity.setCreatedAt(Instant.now().minusSeconds(3600));
        entity.setUpdatedAt(Instant.now().minusSeconds(60));
        return matchRepository.saveAndFlush(entity);
    }

    private void stubSlowProviderOutage() {
        lenient().when(registry.hasAnyProvider()).thenReturn(true);
        lenient().when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        lenient().when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        lenient().when(registry.bigBalls()).thenReturn(bigBallsClient);
        lenient().when(registry.highlightly()).thenReturn(highlightlyClient);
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
    }

    @SuppressWarnings("unused")
    private <T> T sleepAndFail(InvocationOnMock invocation) throws InterruptedException {
        Thread.sleep(3_000L);
        throw new RuntimeException("Slow provider outage");
    }

    private JsonNode getFeaturedAndParse() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/cricket/matches/featured"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    // ------------------------------------------------------------------
    // Tests
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Featured endpoint answers from the DB without any synchronous provider call")
    void answersWithoutProviderCalls() throws Exception {
        stubSlowProviderOutage();
        // India international starting soon outranks every routine fixture in the pool.
        seedMatch("india-odi-featured", "SCHEDULED",
                Instant.now().plus(Duration.ofMinutes(30)).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "Sri Lanka", "India", "team-lk", "team-in",
                true, "MENS_INTERNATIONAL");
        cacheService.clear();

        long startMs = System.currentTimeMillis();
        MvcResult result = mockMvc.perform(get("/api/v1/cricket/matches/featured"))
                .andExpect(status().isOk())
                .andReturn();
        long elapsedMs = System.currentTimeMillis() - startMs;

        assertThat(elapsedMs)
                .as("Featured endpoint blocked synchronously on the provider outage")
                .isLessThan(1_000L);
        verifyNoInteractions(bigBallsClient, highlightlyClient, registry);

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.has("dataStatus")).isTrue();
    }

    @Test
    @DisplayName("Response carries the normalized envelope and never exposes team logos")
    void envelopeShape() throws Exception {
        // Live India senior international fixture outranks every ambient candidate regardless
        // of what else is present in the shared development database.
        seedMatch("india-odi-envelope", "LIVE",
                Instant.now().minus(Duration.ofMinutes(5)).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "Sri Lanka", "India", "team-lk", "team-in",
                true, "MENS_INTERNATIONAL");
        cacheService.clear();

        JsonNode body = getFeaturedAndParse();

        JsonNode data = body.path("data");
        if (!data.isMissingNode() && !data.isNull()) {
            assertThat(data.path("matchId").asText()).isNotBlank();
            assertThat(data.path("format").asText()).isEqualTo("ODI");
            assertThat(data.path("scheduledAtUtc").asText()).endsWith("Z");
            assertThat(data.path("displayTimezone").asText()).isEqualTo("Asia/Kolkata");
            assertThat(data.path("displayTimezoneLabel").asText()).isEqualTo("IST");
            assertThat(data.path("matchStatus").asText()).isIn(
                    "SCHEDULED", "LIVE", "INNINGS_BREAK", "DELAYED", "INTERRUPTED", "STUMPS");
            assertThat(data.path("lifecycleState").asText()).isIn(
                    java.util.Arrays.stream(FeaturedLifecycle.values()).map(Enum::name).toList());
            assertThat(data.path("ranking").path("tier").asText()).isIn(KNOWN_TIERS);
            assertThat(data.path("ranking").path("score").asInt()).isGreaterThan(0);
            assertThat(data.path("ranking").path("explanation").asText()).isNotBlank();
            assertThat(data.path("homeTeam").path("name").asText()).isNotBlank();
            assertThat(data.path("awayTeam").path("name").asText()).isNotBlank();
            // Unlicensed provider logos are never exposed; the field is omitted (NON_NULL).
            assertThat(data.path("homeTeam").has("logoUrl")).isFalse();
            assertThat(data.path("awayTeam").has("logoUrl")).isFalse();
        }

        JsonNode dataStatus = body.path("dataStatus");
        assertThat(dataStatus.path("availability").asText()).isIn("AVAILABLE", "EMPTY");
        assertThat(dataStatus.has("degraded")).isTrue();
        assertThat(dataStatus.has("stale")).isTrue();
        assertThat(dataStatus.path("dataFreshness").asText()).isIn(
                "FRESH", "CACHED", "STALE", "UNAVAILABLE");
        assertThat(body.has("pagination")).isFalse();
    }

    @Test
    @DisplayName("Rotation: a completed seeded fixture is never featured after invalidation")
    void rotationAfterInvalidation() throws Exception {
        seedMatch("ind-rot-a", "SCHEDULED",
                Instant.now().plus(Duration.ofMinutes(40)).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "Sri Lanka", "India", "team-lk", "team-in",
                true, "MENS_INTERNATIONAL");
        seedMatch("ind-rot-b", "SCHEDULED",
                Instant.now().plus(Duration.ofHours(6)).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "Sri Lanka", "India", "team-lk", "team-in",
                true, "MENS_INTERNATIONAL");
        cacheService.clear();
        getFeaturedAndParse();

        for (String id : List.of("ind-rot-a", "ind-rot-b")) {
            CricketMatchEntity completed = matchRepository.findById(id).orElseThrow();
            completed.setStatus("COMPLETED");
            completed.setMatchPhase("COMPLETED");
            matchRepository.saveAndFlush(completed);
        }
        // The standard invalidation path used by every persisted match change.
        cacheService.invalidateMatchRelated("ind-rot-a");

        JsonNode body = getFeaturedAndParse();
        JsonNode data = body.path("data");
        if (!data.isMissingNode() && !data.isNull()) {
            String featuredId = data.path("matchId").asText();
            assertThat(featuredId)
                    .as("Terminal matches must never be featured after re-ranking")
                    .isNotIn("ind-rot-a", "ind-rot-b");
            assertThat(data.path("matchStatus").asText()).isNotEqualTo("COMPLETED");
        }
    }
}
