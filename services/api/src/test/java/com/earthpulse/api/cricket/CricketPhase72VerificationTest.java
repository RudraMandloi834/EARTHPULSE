package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.dto.BigBallsBattingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsBowlingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsInningsDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketBattingEntry;
import com.earthpulse.api.cricket.model.CricketBowlingEntry;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.repository.CricketMatchPageResult;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketMatchRefreshService;
import com.earthpulse.api.cricket.service.CricketPlayerReadService;
import com.earthpulse.api.cricket.service.CricketProviderHealthService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService.PairClassification;
import com.earthpulse.api.cricket.service.CricketProviderMappingService.PairEvaluation;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketPhase72VerificationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CricketMatchRepository matchRepository;

    @Autowired
    private CricketProviderMappingRepository mappingRepository;

    @Autowired
    private CricketPlayerRepository playerRepository;

    @Autowired
    private CricketProviderMappingService mappingService;

    @Autowired
    private CricketMatchRefreshService refreshService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EntityManager entityManager;

    private static CricketMatchEntity match(String id,
                                            String provider,
                                            String providerId,
                                            String format,
                                            String rawFormat,
                                            String series,
                                            String home,
                                            String away,
                                            String homeId,
                                            String awayId,
                                            OffsetDateTime scheduledAt,
                                            String status) {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider(provider);
        e.setProviderId(providerId);
        e.setPrimaryProvider(provider);
        e.setFormat(format);
        e.setRawFormat(rawFormat);
        e.setSeries(series);
        e.setHeadline(home + " vs " + away);
        e.setTeams("[{\"name\":\"" + home + "\",\"shortName\":null,\"color\":null},"
                + "{\"name\":\"" + away + "\",\"shortName\":null,\"color\":null}]");
        e.setHomeTeamId(homeId);
        e.setAwayTeamId(awayId);
        e.setScheduledAt(scheduledAt);
        e.setStatus(status);
        e.setScorecardAvailable(false);
        e.setCategory("MENS");
        e.setScope("INTERNATIONAL");
        e.setCreatedAt(Instant.now());
        e.setUpdatedAt(Instant.now());
        return e;
    }

    @Test
    @DisplayName("Player endpoint returns verified cached player profile while preserving null attributes")
    void playerEndpointReturnsStoredProfileAndPreservesNulls() throws Exception {
        CricketPlayerEntity player = new CricketPlayerEntity();
        player.setId("p72-player-uuid-001");
        player.setName("Test Phase72 Batter");
        player.setTeam("");
        player.setProvider("BIGBALLS");
        player.setProviderPlayerId("bb-p72-001");
        player.setProfile("{\"role\":\"Batsman\",\"battingStyle\":\"Right-handed\",\"bowlingStyle\":null,\"country\":\"India\",\"dateOfBirth\":null}");
        player.setSummary("[{\"year\":null,\"statistics\":[{\"displayName\":\"battingRuns\",\"value\":1250},{\"displayName\":\"battingAverage\",\"value\":null}]}]");
        player.setUpdatedAt(Instant.now());
        playerRepository.saveAndFlush(player);

        mockMvc.perform(get("/api/v1/cricket/players/p72-player-uuid-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus.availability", is("AVAILABLE")))
                .andExpect(jsonPath("$.data.id", is("p72-player-uuid-001")))
                .andExpect(jsonPath("$.data.name", is("Test Phase72 Batter")))
                .andExpect(jsonPath("$.data.profile.battingStyle", is("Right-handed")))
                .andExpect(jsonPath("$.data.profile.bowlingStyle", is(nullValue())))
                .andExpect(jsonPath("$.data.summary[0].statistics[0].value", is(1250)))
                .andExpect(jsonPath("$.data.summary[0].statistics[1].value", is(nullValue())));

        // Case-insensitive name fallback resolves cleanly from scorecard fallback links
        mockMvc.perform(get("/api/v1/cricket/players/test phase72 batter"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus.availability", is("AVAILABLE")))
                .andExpect(jsonPath("$.data.id", is("p72-player-uuid-001")));
    }

    @Test
    @DisplayName("Uncached player UUID returns PENDING and schedules background refresh without blocking GET; display name returns UNAVAILABLE without provider calls")
    void playerReadServiceHandlesPendingVsUnavailableHonesty() {
        CricketPlayerRepository repo = mock(CricketPlayerRepository.class);
        when(repo.findById(anyString())).thenReturn(Optional.empty());
        when(repo.findByProviderAndProviderPlayerId(anyString(), anyString())).thenReturn(Optional.empty());
        when(repo.findFirstByNameIgnoreCase(anyString())).thenReturn(Optional.empty());

        CricketCacheService cacheService = new CricketCacheService(64);
        CricketMatchRefreshService mockRefresh = mock(CricketMatchRefreshService.class);
        CricketProviderHealthService healthService = mock(CricketProviderHealthService.class);
        when(healthService.findHealth(any())).thenReturn(Optional.empty());

        CricketPlayerReadService service = new CricketPlayerReadService(
                repo, cacheService, mockRefresh, healthService, objectMapper);

        // Display name fallback ("RG Sharma") must stay DB-only -> UNAVAILABLE, zero upstream calls
        CricketResponse<CricketPlayer> nameResp = service.getPlayer("RG Sharma", null);
        assertThat(nameResp.data()).isNull();
        assertThat(nameResp.dataStatus().availability()).isEqualTo("UNAVAILABLE");
        verify(mockRefresh, never()).triggerPlayerRefreshIfDue(anyString(), any());

        // Real uncached UUID returns PENDING immediately and queues async refresh
        String uuid = "12345678-1234-1234-1234-1234567890ab";
        CricketResponse<CricketPlayer> uuidResp = service.getPlayer(uuid, CricketProvider.BIGBALLS);
        assertThat(uuidResp.data()).isNull();
        assertThat(uuidResp.dataStatus().availability()).isEqualTo("PENDING");
        verify(mockRefresh).triggerPlayerRefreshIfDue(uuid, CricketProvider.BIGBALLS);

        // When provider is DOWN, even UUID returns UNAVAILABLE and schedules nothing
        CricketProviderHealthEntity downHealth = new CricketProviderHealthEntity();
        downHealth.setProvider("BIGBALLS");
        downHealth.setStatus("DOWN");
        when(healthService.findHealth(CricketProvider.BIGBALLS)).thenReturn(Optional.of(downHealth));

        CricketCacheService coldCache = new CricketCacheService(64);
        CricketPlayerReadService degradedService = new CricketPlayerReadService(
                repo, coldCache, mockRefresh, healthService, objectMapper);
        String secondUuid = "87654321-4321-4321-4321-ba0987654321";
        CricketResponse<CricketPlayer> degradedResp = degradedService.getPlayer(secondUuid, CricketProvider.BIGBALLS);
        assertThat(degradedResp.dataStatus().availability()).isEqualTo("UNAVAILABLE");
        assertThat(degradedResp.dataStatus().degraded()).isTrue();
    }

    @Test
    @DisplayName("Scorecard parser preserves BigBalls batting and bowling playerId and serializes cleanly")
    @SuppressWarnings("unchecked")
    void scorecardEntriesPreservePlayerIdsAndBackwardCompatibility() throws Exception {
        BigBallsInningsDto inningsDto = new BigBallsInningsDto(
                1,
                "India",
                null,
                List.of(new BigBallsBattingRowDto("p-bat-1", "Yashasvi Jaiswal", 74, 42, 8, 3, "176.19", "bowled", "p-bowl-1")),
                List.of(new BigBallsBowlingRowDto("p-bowl-1", "Mitchell Starc", "4.0", 0, 32, 2, "8.00", 1, 0)));

        List<CricketInnings> parsed = (List<CricketInnings>) ReflectionTestUtils.invokeMethod(
                refreshService, "toInnings", List.of(inningsDto));

        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0).batting()).hasSize(1);
        assertThat(parsed.get(0).batting().get(0).playerId()).isEqualTo("p-bat-1");
        assertThat(parsed.get(0).batting().get(0).dismissal()).isEqualTo("bowled · Mitchell Starc");
        assertThat(parsed.get(0).bowling()).hasSize(1);
        assertThat(parsed.get(0).bowling().get(0).playerId()).isEqualTo("p-bowl-1");

        // Backward-compatible constructors retain null playerId and omit from JSON
        CricketBattingEntry legacyBat = new CricketBattingEntry("Legacy Batter", 12, 10, "120.00");
        CricketBowlingEntry legacyBowl = new CricketBowlingEntry("Legacy Bowler", "2.0", 0, 14, 1);
        assertThat(legacyBat.playerId()).isNull();
        assertThat(legacyBowl.playerId()).isNull();
        assertThat(objectMapper.writeValueAsString(legacyBat)).doesNotContain("playerId");
    }

    @Test
    @DisplayName("Format enrichment uses confirmed partner evidence only, never infers from series names, and preserves contradictory formats as LIKELY_DUPLICATE")
    void formatEnrichmentAndContradictionClassification() {
        OffsetDateTime time = OffsetDateTime.of(2026, 12, 17, 8, 0, 0, 0, ZoneOffset.UTC);

        CricketMatchEntity bb = match(
                "p72-fmt-bb", "BIGBALLS", "bb-fmt-1",
                null, "Match", "England tour of South Africa",
                "South Africa", "England", "team-sa-1", "team-eng-1",
                time, "SCHEDULED");
        CricketMatchEntity hl = match(
                "p72-fmt-hl", "HIGHLIGHTLY", "hl-fmt-1",
                "TEST", "TEST", "England tour of South Africa",
                "South Africa", "England", "team-sa-1", "team-eng-1",
                time, "SCHEDULED");

        PairEvaluation confirmed = mappingService.classifyCrossProviderPair(bb, hl, false);
        assertThat(confirmed.classification()).isEqualTo(PairClassification.CONFIRMED_DUPLICATE);

        OffsetDateTime future = OffsetDateTime.of(2099, 6, 15, 8, 0, 0, 0, ZoneOffset.UTC);
        CricketMatchEntity isolatedBb = match(
                "p72-iso-bb-" + UUID.randomUUID(), "BIGBALLS", "bb-iso-991",
                null, "Unspecified", "England tour of South Africa",
                "England", "South Africa", null, null,
                future, "SCHEDULED");
        CricketMatchEntity isolatedHl = match(
                "p72-iso-hl-" + UUID.randomUUID(), "HIGHLIGHTLY", "hl-iso-992",
                "TEST", "Test Match", "England tour of South Africa",
                "South Africa", "England", null, null,
                future, "SCHEDULED");
        CricketMatchEntity unPairedBilateral = match(
                "p72-iso-unpaired-" + UUID.randomUUID(), "BIGBALLS", "bb-iso-993",
                null, null, "Sri Lanka tour of India",
                "India", "Sri Lanka", null, null,
                future.plusHours(4), "SCHEDULED");

        matchRepository.saveAllAndFlush(List.of(isolatedBb, isolatedHl, unPairedBilateral));

        CricketProviderMappingService.ReconciliationReport report =
                mappingService.reconcileStoredMatches(future.minusHours(12), future.plusHours(12));
        assertThat(report.potentialDuplicatesRecorded()).isGreaterThanOrEqualTo(1);

        entityManager.flush();
        entityManager.clear();

        CricketMatchEntity reloadedBb = matchRepository.findById(isolatedBb.getId()).orElseThrow();
        CricketMatchEntity reloadedUnpaired = matchRepository.findById(unPairedBilateral.getId()).orElseThrow();

        // Confirmed cross-provider match enriches missing format while preserving raw_format & provider_id
        assertThat(reloadedBb.getFormat()).isEqualTo("TEST");
        assertThat(reloadedBb.getRawFormat()).isEqualTo("Unspecified");
        assertThat(reloadedBb.getProviderId()).isEqualTo("bb-iso-991");

        // Non-inference rule: un-paired bilateral tour keeps format null/UNKNOWN
        assertThat(reloadedUnpaired.getFormat()).isNull();

        // Contradictory T20I vs ODI stays LIKELY_DUPLICATE without overwriting format
        CricketMatchEntity uaeT20i = match(
                "p72-contra-1", "BIGBALLS", "bb-c1",
                "T20I", "t20i", "ICC Cricket World Cup Qualifier Play-off",
                "United Arab Emirates", "Italy", "team-uae", "team-ita",
                future, "SCHEDULED");
        CricketMatchEntity uaeOdi = match(
                "p72-contra-2", "HIGHLIGHTLY", "hl-c1",
                "ODI", "ODI", "ICC Cricket World Cup Qualifier Play-off",
                "UAE", "Italy", "team-uae", "team-ita",
                future, "SCHEDULED");
        PairEvaluation contradiction = mappingService.classifyCrossProviderPair(uaeT20i, uaeOdi, false);
        assertThat(contradiction.classification()).isEqualTo(PairClassification.LIKELY_DUPLICATE);
        assertThat(contradiction.reason()).isEqualTo("format_contradiction");
    }

    @Test
    @DisplayName("Cross-provider reconciliation merges unambiguous T20I vs T20 pairs non-destructively while keeping likely-duplicate siblings and distinct 24h fixtures separate")
    void crossProviderT20ReconciliationVsLikelyDuplicateVsDistinct() {
        OffsetDateTime t = OffsetDateTime.of(2099, 7, 10, 14, 30, 0, 0, ZoneOffset.UTC);

        // 1. Confirmed T20I vs T20 pair (Big Balls generic placeholder series vs real franchise T20 series)
        CricketMatchEntity bbGeneric = match(
                "p72-t20-bb-" + UUID.randomUUID(), "BIGBALLS", "bb-t20-881",
                "T20I", "t20i", "T20I Cricket",
                "Dubai Capitals", "Sharjah Warriorz", null, null,
                t, "SCHEDULED");
        bbGeneric.setScope("INTERNATIONAL");
        CricketMatchEntity hlFranchise = match(
                "p72-t20-hl-" + UUID.randomUUID(), "HIGHLIGHTLY", "hl-t20-882",
                "T20", "T20", "International League T20",
                "Dubai Capitals", "Sharjah Warriorz", null, null,
                t, "SCHEDULED");
        hlFranchise.setScope("FRANCHISE");

        PairEvaluation t20Eval = mappingService.classifyCrossProviderPair(bbGeneric, hlFranchise, false);
        assertThat(t20Eval.classification()).isEqualTo(PairClassification.CONFIRMED_DUPLICATE);

        // 2. Sibling 1-to-many ambiguity stays LIKELY_DUPLICATE and must NOT merge
        PairEvaluation siblingEval = mappingService.classifyCrossProviderPair(bbGeneric, hlFranchise, true);
        assertThat(siblingEval.classification()).isEqualTo(PairClassification.LIKELY_DUPLICATE);
        assertThat(siblingEval.reason()).isEqualTo("ambiguous_provider_siblings");

        // 3. Separate day (24h apart) stays DISTINCT_FIXTURE
        CricketMatchEntity nextDay = match(
                "p72-nextday", "HIGHLIGHTLY", "hl-nextday-1",
                "T20I", "T20I", "Bhutan Tri-Nation T20I Series",
                "Dubai Capitals", "Sharjah Warriorz", null, null,
                t.plusHours(24), "SCHEDULED");
        nextDay.setScope("INTERNATIONAL");
        PairEvaluation distinctEval = mappingService.classifyCrossProviderPair(bbGeneric, nextDay, false);
        assertThat(distinctEval.classification()).isEqualTo(PairClassification.DISTINCT_FIXTURE);

        // 4. Gender / age separation: India Men vs India Women NEVER classify as duplicates
        CricketMatchEntity indiaMen = match(
                "p72-ind-m", "BIGBALLS", "bb-ind-m",
                "T20I", "t20i", "Bilateral T20I Series",
                "India", "Australia", "team-in-m", "team-au-m",
                t, "SCHEDULED");
        CricketMatchEntity indiaWomen = match(
                "p72-ind-w", "HIGHLIGHTLY", "hl-ind-w",
                "T20I", "T20I", "Women T20I Series",
                "India Women", "Australia Women", "team-in-w", "team-au-w",
                t, "SCHEDULED");
        indiaWomen.setCategory("WOMENS");
        PairEvaluation genderEval = mappingService.classifyCrossProviderPair(indiaMen, indiaWomen, false);
        assertThat(genderEval.classification()).isEqualTo(PairClassification.DISTINCT_FIXTURE);

        // 5. Verify non-destructive DB merge hides secondary row from paginated query & competition aggregation
        matchRepository.saveAllAndFlush(List.of(bbGeneric, hlFranchise));
        mappingService.reconcileStoredMatches(t.minusHours(4), t.plusHours(4));
        entityManager.flush();
        entityManager.clear();

        // Both physical rows preserved (zero deletion!)
        assertThat(matchRepository.findById(bbGeneric.getId())).isPresent();
        assertThat(matchRepository.findById(hlFranchise.getId())).isPresent();

        // Highlightly mapping points cleanly to canonical Big Balls match
        CricketProviderMappingEntity linked = mappingRepository
                .findByProviderAndProviderId("HIGHLIGHTLY", "hl-t20-882")
                .orElseThrow();
        assertThat(linked.getInternalId()).isEqualTo(bbGeneric.getId());

        // Paginated repository query deduplicates to 1 item for "Dubai Capitals"
        CricketMatchPageResult page = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, null, null, null, null, "Dubai Capitals", null, null, null, null, "Asia/Kolkata", 0),
                20).orElseThrow();
        long matchingIds = page.rows().stream()
                .filter(m -> m.id().equals(bbGeneric.getId()) || m.id().equals(hlFranchise.getId()))
                .count();
        // Primary generic series placeholder ("T20I Cricket") is enriched with confirmed series name
        assertThat(matchRepository.findById(bbGeneric.getId()).orElseThrow().getSeries())
                .isEqualTo("International League T20");
        assertThat(matchingIds).isEqualTo(1L);
    }
}
