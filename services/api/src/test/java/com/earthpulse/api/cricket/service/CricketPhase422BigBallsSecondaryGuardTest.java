package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchPageResult;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phase 4.2.2 regression suite (rolled back per test against PostgreSQL) verifying
 * that Big Balls ingestion mapping to an existing Highlightly-primary canonical
 * match preserves canonical provider identity, metadata, and uniqueness constraints.
 */
@SpringBootTest
@Transactional
class CricketPhase422BigBallsSecondaryGuardTest {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketProviderMappingRepository mappingRepository;
    @Autowired private CricketProviderMappingService mappingService;
    @Autowired private CricketConflictService conflictService;
    @Autowired private CricketLiveStateRepository liveStateRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketStandingRepository standingRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketSeriesProviderMappingRepository seriesMappingRepository;
    @Autowired private CricketTeamIdentityService teamIdentityService;
    @Autowired private CricketTeamRepository teamRepository;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager entityManager;

    private String uniqueToken() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    @DisplayName("1. Big Balls secondary ID linked to Highlightly canonical match preserves canonical identity and metadata")
    void bigBallsSecondaryLinkedToHighlightlyCanonicalPreservesIdentity() throws Exception {
        String tok = uniqueToken();
        OffsetDateTime kickoff = OffsetDateTime.parse("2099-07-17T08:00:00Z");
        String canonId = "p422-grp081-" + tok;
        String hlPid = "hl-53398627-" + tok;
        String bbSecPid = "bb-297594bf-" + tok;

        // GRP-081 style canonical match: South Africa vs England Test (Highlightly)
        CricketMatchEntity hlCanon = saveMatch(
                canonId, "HIGHLIGHTLY", hlPid, "HIGHLIGHTLY",
                "SCHEDULED", "NOT_STARTED", "TEST", "England in South Africa",
                "The Wanderers Stadium, Johannesburg", "South Africa vs England",
                "team-za-south-africa-mens-senior", "team-gb-england-mens-senior",
                "MENS", "INTERNATIONAL", false, null, kickoff, null);
        saveMapping("HIGHLIGHTLY", hlPid, canonId, null);

        BigBallsMatchDto bbIncoming = new BigBallsMatchDto(
                bbSecPid, "cricket", "England tour of South Africa", null, null,
                new TeamDto("t-za", "South Africa", "RSA", null),
                new TeamDto("t-eng", "England", "ENG", null),
                "2099-07-17T08:00:00Z", "scheduled", null, null, null);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(bbIncoming));

        CricketMatchRefreshService refresh = createRefreshService(bbClient);
        try {
            refresh.refreshScheduledFixtures(25);
        } finally {
            refresh.shutdown();
        }
        entityManager.flush();
        entityManager.clear();

        CricketMatchEntity stored = matchRepository.findById(canonId).orElseThrow();
        assertThat(stored.getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getProviderId()).isEqualTo(hlPid);
        assertThat(stored.getPrimaryProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getSeries()).isEqualTo("England in South Africa");
        assertThat(stored.getFormat()).isEqualTo("TEST");
        assertThat(stored.getVenue()).isEqualTo("The Wanderers Stadium, Johannesburg");
        assertThat(stored.getScheduledAt().toInstant()).isEqualTo(kickoff.toInstant());
        assertThat(mappingRepository.findByProviderAndProviderId("BIGBALLS", bbSecPid))
                .isPresent()
                .get()
                .extracting(CricketProviderMappingEntity::getInternalId)
                .isEqualTo(canonId);
    }

    @Test
    @DisplayName("2. Big Balls primary ID linked to another Big Balls canonical match preserves primary alias behavior")
    void bigBallsPrimaryAliasPreservesExistingBehavior() throws Exception {
        String tok = uniqueToken();
        OffsetDateTime kickoff = OffsetDateTime.parse("2099-07-17T08:15:00Z");
        String canonId = "p422-bb-canon-" + tok;
        String bbPrimPid = "bb-390bc919-" + tok;
        String bbAliasPid = "bb-b426769a-" + tok;

        // Resolve the same canonical team IDs the Big Balls alias payload will resolve to,
        // so same-provider candidate matching links the alias to this canonical row.
        CricketTeamIdentityService.ResolvedTeam hh = teamIdentityService.resolveTeam(
                CricketProvider.BIGBALLS, new TeamDto("t-hh", "Hobart Hurricanes", "HH", null), "Big Bash League");
        CricketTeamIdentityService.ResolvedTeam bh = teamIdentityService.resolveTeam(
                CricketProvider.BIGBALLS, new TeamDto("t-bh", "Brisbane Heat", "BH", null), "Big Bash League");

        CricketMatchEntity bbCanon = saveMatch(
                canonId, "BIGBALLS", bbPrimPid, "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "T20", "Big Bash League",
                "Bellerive Oval, Hobart", "Hobart Hurricanes vs Brisbane Heat",
                hh.teamId(), bh.teamId(),
                "MENS", "FRANCHISE", false, null, kickoff, null);
        saveMapping("BIGBALLS", bbPrimPid, canonId, null);

        BigBallsMatchDto bbAliasIncoming = new BigBallsMatchDto(
                bbAliasPid, "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t-hh", "Hobart Hurricanes", "HH", null),
                new TeamDto("t-bh", "Brisbane Heat", "BH", null),
                "2099-07-17T08:15:00Z", "live", new BigBallsScoreDto(112, 0), null, null);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(bbAliasIncoming));

        CricketMatchRefreshService refresh = createRefreshService(bbClient);
        try {
            refresh.refreshScheduledFixtures(25);
        } finally {
            refresh.shutdown();
        }
        entityManager.flush();
        entityManager.clear();

        CricketMatchEntity stored = matchRepository.findById(canonId).orElseThrow();
        assertThat(stored.getProvider()).isEqualTo("BIGBALLS");
        assertThat(stored.getProviderId()).isEqualTo(bbPrimPid);
        assertThat(stored.getPrimaryProvider()).isEqualTo("BIGBALLS");
        assertThat(stored.getSeries()).isEqualTo("Big Bash League");
        assertThat(stored.getFormat()).isEqualTo("T20");
        assertThat(stored.getVenue()).isEqualTo("Bellerive Oval, Hobart");
        assertThat(stored.getStatus()).isEqualTo("LIVE");
        assertThat(mappingRepository.findByProviderAndProviderId("BIGBALLS", bbAliasPid))
                .isPresent()
                .get()
                .extracting(CricketProviderMappingEntity::getInternalId)
                .isEqualTo(canonId);
    }

    @Test
    @DisplayName("3 & 4 & 8 & 9 & 10. Repeated ingestion and multiple Big Balls IDs mapped to one Highlightly canonical match stay idempotent without duplicates or identity overwrite")
    void repeatedAndMultipleBigBallsIdsMappedToHighlightlyAreIdempotentWithoutDuplicates() throws Exception {
        String tok = uniqueToken();
        OffsetDateTime kickoff = OffsetDateTime.parse("2099-07-19T03:15:00Z");
        // GRP-088 Karnataka vs Assam (3 Big Balls IDs mapped to Highlightly 54139927)
        String canonId = "p422-grp088-" + tok;
        String hlPid = "hl-54139927-" + tok;
        String bb1 = "bb-4f9450c9-" + tok;
        String bb2 = "bb-eaff3a64-" + tok;
        String bb3 = "bb-b99209c8-" + tok;

        saveMatch(canonId, "HIGHLIGHTLY", hlPid, "HIGHLIGHTLY",
                "SCHEDULED", "NOT_STARTED", "ODI", "Vijay Hazare Trophy",
                "JSCA Oval Ground, Ranchi", "Karnataka vs Assam",
                "team-in-dom-karnataka", "team-in-dom-assam",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", kickoff, null);
        saveMapping("HIGHLIGHTLY", hlPid, canonId, null);
        saveMapping("BIGBALLS", bb1, canonId, null);
        saveMapping("BIGBALLS", bb2, canonId, null);
        saveMapping("BIGBALLS", bb3, canonId, null);
        entityManager.flush();

        long matchesBefore = matchRepository.count();
        long mappingsBefore = mappingRepository.count();

        BigBallsMatchDto dto1 = new BigBallsMatchDto(bb1, "cricket", "ODI Cricket", null, null,
                new TeamDto("t1", "Karnataka", null, null), new TeamDto("t2", "Assam", null, null),
                "2099-07-19T03:30:00Z", "scheduled", null, null, null);
        BigBallsMatchDto dto2 = new BigBallsMatchDto(bb2, "cricket", "ODI Cricket", null, null,
                new TeamDto("t1", "Karnataka", null, null), new TeamDto("t2", "Assam", null, null),
                "2099-07-19T03:30:00Z", "scheduled", null, null, null);
        BigBallsMatchDto dto3 = new BigBallsMatchDto(bb3, "cricket", "ODI Cricket", null, null,
                new TeamDto("t1", "Karnataka", null, null), new TeamDto("t2", "Assam", null, null),
                "2099-07-19T03:30:00Z", "scheduled", null, null, null);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(dto1, dto2, dto3));

        CricketMatchRefreshService refresh = createRefreshService(bbClient);
        try {
            // Execute twice to verify idempotent repeated ingestion
            refresh.refreshScheduledFixtures(25);
            refresh.refreshScheduledFixtures(25);
        } finally {
            refresh.shutdown();
        }
        entityManager.flush();
        entityManager.clear();

        assertThat(matchRepository.count()).isEqualTo(matchesBefore);
        assertThat(mappingRepository.count()).isEqualTo(mappingsBefore);

        CricketMatchEntity stored = matchRepository.findById(canonId).orElseThrow();
        assertThat(stored.getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getProviderId()).isEqualTo(hlPid);
        assertThat(stored.getPrimaryProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getSeries()).isEqualTo("Vijay Hazare Trophy");
        assertThat(stored.getVenue()).isEqualTo("JSCA Oval Ground, Ranchi");
        assertThat(stored.getScheduledAt().toInstant()).isEqualTo(kickoff.toInstant());
        assertThat(stored.isIndiaMatch()).isTrue();
        assertThat(stored.getIndiaCategory()).isEqualTo("DOMESTIC_INDIA");

        assertThat(mappingRepository.findByInternalId(canonId)).hasSize(4);
    }

    @Test
    @DisplayName("5 & 7. Existing retained Big Balls secondary row with uq_cricket_match_provider_provider_id does NOT crash on Big Balls ingestion or detail refresh, and keeps upcoming match visible")
    void existingProviderIdCollisionWithSupersededSecondaryDoesNotCrashAndRemainsDiscoverable() throws Exception {
        String tok = uniqueToken();
        OffsetDateTime kickoff = OffsetDateTime.parse("2099-07-19T03:30:00Z");
        // Blocked Batch 1 pattern (GRP-089 Chandigarh vs Goa & GRP-090 HP vs Chhattisgarh / GRP-091 Gujarat vs Hyderabad):
        // Highlightly primary row + TWO retained Big Balls duplicate rows owning (BIGBALLS, bb1) and (BIGBALLS, bb2)
        String canonId = "p422-grp089-p-" + tok;
        String secId1 = "p422-grp089-s1-" + tok;
        String secId2 = "p422-grp089-s2-" + tok;
        String hlPid = "hl-54139752-" + tok;
        String bbPid1 = "bb-9eb95aaf-" + tok;
        String bbPid2 = "bb-8af427c5-" + tok;

        saveMatch(canonId, "HIGHLIGHTLY", hlPid, "HIGHLIGHTLY",
                "SCHEDULED", "NOT_STARTED", "ODI", "Vijay Hazare Trophy",
                "Lal Bahadur Shastri Stadium, Anand", "Chandigarh vs Goa",
                "team-in-dom-chandigarh", "team-in-dom-goa",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", kickoff, null);
        // Retained superseded Big Balls duplicate rows still owning (provider='BIGBALLS', provider_id=bbPid1/2)
        saveMatch(secId1, "BIGBALLS", bbPid1, "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "ODI", "ODI Cricket",
                null, "Goa vs Chandigarh",
                "team-in-dom-goa", "team-in-dom-chandigarh",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", kickoff, null);
        saveMatch(secId2, "BIGBALLS", bbPid2, "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "ODI", "ODI Cricket",
                null, "Goa vs Chandigarh",
                "team-in-dom-goa", "team-in-dom-chandigarh",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", kickoff, null);

        saveMapping("HIGHLIGHTLY", hlPid, canonId, null);
        // Superseded mappings re-pointed to canonId while physical secondary rows remain in cricket_matches
        saveMapping("BIGBALLS", bbPid1, canonId, "SUPERSEDED_CANONICAL_LINK");
        saveMapping("BIGBALLS", bbPid2, canonId, "SUPERSEDED_CANONICAL_LINK");
        entityManager.flush();

        long matchesBefore = matchRepository.count();

        BigBallsMatchDto bbDto1 = new BigBallsMatchDto(bbPid1, "cricket", "ODI Cricket", null, null,
                new TeamDto("t-g", "Goa", null, null), new TeamDto("t-c", "Chandigarh", null, null),
                "2099-07-19T03:30:00Z", "scheduled", null, null, null);
        BigBallsMatchDto bbDto2 = new BigBallsMatchDto(bbPid2, "cricket", "ODI Cricket", null, null,
                new TeamDto("t-g", "Goa", null, null), new TeamDto("t-c", "Chandigarh", null, null),
                "2099-07-19T03:30:00Z", "scheduled", null, null, null);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(bbDto1, bbDto2));
        when(bbClient.fetchMatch(bbPid1)).thenReturn(bbDto1);
        when(bbClient.fetchState(bbPid1)).thenReturn(new BigBallsMatchStateResponseDto(bbPid1, null, null));

        CricketMatchRefreshService refresh = createRefreshService(bbClient);
        try {
            // Must NOT throw DataIntegrityViolationException on uq_cricket_match_provider_provider_id
            refresh.refreshScheduledFixtures(25);
            refresh.refreshMatchDetail(canonId);
        } finally {
            refresh.shutdown();
        }
        entityManager.flush();
        entityManager.clear();

        assertThat(matchRepository.count()).isEqualTo(matchesBefore);

        CricketMatchEntity canonicalAfter = matchRepository.findById(canonId).orElseThrow();
        assertThat(canonicalAfter.getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(canonicalAfter.getProviderId()).isEqualTo(hlPid);
        assertThat(canonicalAfter.getPrimaryProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(canonicalAfter.getHeadline()).isEqualTo("Chandigarh vs Goa");

        // Canonical resolution redirects secondary IDs to canonId and upcoming scheduled search returns only canonId
        assertThat(mappingService.resolveCanonicalMatchId(matchRepository.findById(secId1).orElseThrow()))
                .contains(canonId);
        CricketMatchPageResult page = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, null, null, null, null, "Chandigarh", null, null, null, null, "Asia/Kolkata", 0),
                50).orElseThrow();
        assertThat(page.rows().stream().map(r -> r.id()).filter(id -> id.equals(canonId) || id.equals(secId1) || id.equals(secId2)))
                .containsExactly(canonId);
    }

    @Test
    @DisplayName("5b. Orphan unmapped Big Balls owner row collision never attempts duplicate insert or identity hijack")
    void unmappedOwnedBigBallsIdCollisionSafelyResolvesWithoutDuplicateInsert() throws Exception {
        String tok = uniqueToken();
        OffsetDateTime kickoff = OffsetDateTime.parse("2099-07-19T03:30:00Z");
        // GRP-090 Himachal Pradesh vs Chhattisgarh with an existing BIGBALLS row missing a provider_mapping row
        String existingBbId = "p422-grp090-bb-" + tok;
        String bbPid = "bb-d157d938-" + tok;

        saveMatch(existingBbId, "BIGBALLS", bbPid, "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "ODI", "ODI Cricket",
                null, "Himachal Pradesh vs Chhattisgarh",
                "team-in-dom-himachal-pradesh", "team-in-dom-chhattisgarh",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", kickoff, null);
        entityManager.flush();

        long matchesBefore = matchRepository.count();

        BigBallsMatchDto bbDto = new BigBallsMatchDto(bbPid, "cricket", "ODI Cricket", null, null,
                new TeamDto("t-hp", "Himachal Pradesh", "HP", null),
                new TeamDto("t-cg", "Chhattisgarh", null, null),
                "2099-07-19T03:30:00Z", "scheduled", null, null, null);
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(bbDto));

        CricketMatchRefreshService refresh = createRefreshService(bbClient);
        try {
            refresh.refreshScheduledFixtures(25);
        } finally {
            refresh.shutdown();
        }
        entityManager.flush();
        entityManager.clear();

        assertThat(matchRepository.count()).isEqualTo(matchesBefore);
        assertThat(mappingRepository.findByProviderAndProviderId("BIGBALLS", bbPid))
                .isPresent()
                .get()
                .extracting(CricketProviderMappingEntity::getInternalId)
                .isEqualTo(existingBbId);
    }

    @Test
    @DisplayName("6 & 9 & 10. Completed Highlightly canonical match (GRP-026 / GRP-059 style) receiving stale scheduled or sparse finished Big Balls secondary preserves COMPLETED status, score/result, teams, and identity")
    void completedHighlightlyMatchPreservedAgainstStaleAndSparseSecondaryUpdates() throws Exception {
        String tok = uniqueToken();
        OffsetDateTime kickoff = OffsetDateTime.parse("2099-07-13T09:00:00Z");
        // GRP-026 India Women Under-19s vs Pakistan Women Under-19s
        String canonId = "p422-grp026-" + tok;
        String secBbRow = "p422-grp026-s-" + tok;
        String hlPid = "hl-54814377-" + tok;
        String bbSecPid = "bb-d3c50e3d-" + tok;

        String richScoreJson = objectMapper.writeValueAsString(
                new CricketScore(null, 188, 4, "IND-WMN U19 won by 99 runs", 188, 89));
        saveMatch(canonId, "HIGHLIGHTLY", hlPid, "HIGHLIGHTLY",
                "COMPLETED", "COMPLETED", "T20", "Under-19 Women's T20 Asia Cup",
                "ICC Academy Ground No 2, Dubai", "India Women Under-19s vs Pakistan Women Under-19s",
                "team-in-india-womens-u19", "team-pk-pakistan-womens-u19",
                "WOMENS", "INTERNATIONAL", true, "YOUTH_U19", kickoff, richScoreJson);
        saveMatch(secBbRow, "BIGBALLS", bbSecPid, "BIGBALLS",
                "COMPLETED", "COMPLETED", "T20I", "T20I Cricket",
                null, "Pakistan Women U19 vs India Women U19",
                "team-pk-pakistan-womens-u19", "team-in-india-womens-u19",
                "WOMENS", "INTERNATIONAL", true, "YOUTH_U19", kickoff, null);
        saveMapping("HIGHLIGHTLY", hlPid, canonId, null);
        saveMapping("BIGBALLS", bbSecPid, canonId, "SUPERSEDED_CANONICAL_LINK");
        entityManager.flush();

        // First: stale "scheduled" payload arriving for the completed fixture; Second: sparse "finished" swapped payload
        BigBallsMatchDto staleScheduledDto = new BigBallsMatchDto(
                bbSecPid, "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t-pak", "Pakistan Women U19", "PAKW-U19", null),
                new TeamDto("t-ind", "India Women U19", "IND W-U19", null),
                "2099-07-13T09:00:00Z", "scheduled", new BigBallsScoreDto(0, 0), null, null);
        BigBallsMatchDto sparseFinishedDto = new BigBallsMatchDto(
                bbSecPid, "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t-pak", "Pakistan Women U19", "PAKW-U19", null),
                new TeamDto("t-ind", "India Women U19", "IND W-U19", null),
                "2099-07-13T09:00:00Z", "finished", new BigBallsScoreDto(89, 188), null, null);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(staleScheduledDto));

        CricketMatchRefreshService refresh = createRefreshService(bbClient);
        try {
            refresh.refreshScheduledFixtures(25);
            when(bbClient.fetchMatches(anyInt())).thenReturn(List.of(sparseFinishedDto));
            refresh.refreshScheduledFixtures(25);
        } finally {
            refresh.shutdown();
        }
        entityManager.flush();
        entityManager.clear();

        CricketMatchEntity stored = matchRepository.findById(canonId).orElseThrow();
        assertThat(stored.getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getProviderId()).isEqualTo(hlPid);
        assertThat(stored.getPrimaryProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(stored.getStatus()).isEqualTo("COMPLETED");
        assertThat(stored.getMatchPhase()).isEqualTo("COMPLETED");
        assertThat(stored.getSeries()).isEqualTo("Under-19 Women's T20 Asia Cup");
        assertThat(stored.getFormat()).isEqualTo("T20");
        assertThat(stored.getHomeTeamId()).isEqualTo("team-in-india-womens-u19");
        assertThat(stored.getAwayTeamId()).isEqualTo("team-pk-pakistan-womens-u19");
        CricketScore finalScore = objectMapper.readValue(stored.getScore(), CricketScore.class);
        assertThat(finalScore.result()).isEqualTo("IND-WMN U19 won by 99 runs");
        assertThat(finalScore.wickets()).isEqualTo(4);
        assertThat(finalScore.homeScore()).isEqualTo(188);
        assertThat(finalScore.awayScore()).isEqualTo(89);
    }

    private CricketMatchRefreshService createRefreshService(BigBallsCricketClient bbClient) {
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(false);
        when(registry.highlightly()).thenReturn(mock(HighlightlyCricketClient.class));
        return new CricketMatchRefreshService(
                registry,
                mappingService,
                conflictService,
                mock(CricketProviderHealthService.class),
                new CricketCacheService(128),
                matchRepository,
                liveStateRepository,
                scorecardRepository,
                seriesRepository,
                standingRepository,
                playerRepository,
                objectMapper,
                CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP,
                teamIdentityService,
                seriesMappingRepository,
                Runnable::run,
                Clock.fixed(Instant.parse("2099-07-17T06:00:00Z"), ZoneOffset.UTC));
    }

    private CricketMatchEntity saveMatch(String id, String provider, String providerId, String primaryProvider,
                                         String status, String phase, String format, String series,
                                         String venue, String headline, String homeTeamId, String awayTeamId,
                                         String category, String scope, boolean indiaMatch, String indiaCategory,
                                         OffsetDateTime scheduledAt, String scoreJson) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        ensureTeam(homeTeamId);
        ensureTeam(awayTeamId);
        e.setProvider(provider);
        e.setProviderId(providerId);
        e.setPrimaryProvider(primaryProvider);
        e.setStatus(status);
        e.setMatchPhase(phase);
        e.setFormat(format);
        e.setSeries(series);
        e.setVenue(venue);
        e.setHeadline(headline);
        String[] split = headline.split(" vs ");
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef(split[0], null, null),
                new TeamRef(split.length > 1 ? split[1] : "Away", null, null))));
        e.setHomeTeamId(homeTeamId);
        e.setAwayTeamId(awayTeamId);
        e.setCategory(category);
        e.setScope(scope);
        e.setIndiaMatch(indiaMatch);
        e.setIndiaCategory(indiaCategory);
        e.setScheduledAt(scheduledAt);
        e.setScore(scoreJson);
        e.setCreatedAt(Instant.now());
        e.setUpdatedAt(Instant.now());
        return matchRepository.save(e);
    }

    private void saveMapping(String provider, String providerId, String internalId, String lifecyclePolicy) {
        CricketProviderMappingEntity pm = new CricketProviderMappingEntity();
        pm.setProvider(provider);
        pm.setProviderId(providerId);
        pm.setInternalId(internalId);
        pm.setConfidence(0.95);
        pm.setEvidence(lifecyclePolicy == null
                ? "{\"reason\":\"canonical_primary\"}"
                : "{\"lifecyclePolicy\":\"" + lifecyclePolicy + "\"}");
        pm.setCreatedAt(Instant.now());
        pm.setUpdatedAt(Instant.now());
        mappingRepository.save(pm);
    }

    /**
     * Ensures the canonical team row referenced by a fixture match exists so the
     * {@code fk_cricket_matches_home_team_id} / {@code fk_cricket_matches_away_team_id}
     * constraints hold without relying on pre-seeded canonical teams. Rows are created
     * inside the per-test transaction and rolled back.
     */
    private void ensureTeam(String teamId) {
        if (teamId == null || teamId.isBlank() || teamRepository.existsById(teamId)) {
            return;
        }
        CricketTeamEntity team = new CricketTeamEntity();
        team.setId(teamId);
        team.setCanonicalName(teamId);
        team.setNormalizedKey("p422-fixture:" + teamId);
        team.setCreatedAt(Instant.now());
        team.setUpdatedAt(Instant.now());
        teamRepository.save(team);
    }
}
