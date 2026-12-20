package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsBattingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsInningsDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardMetaDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.entity.CricketTeamAliasEntity;
import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.repository.CricketTeamAliasRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketPhase61ReconciliationTest {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketLiveStateRepository liveStateRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketStandingRepository standingRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketSeriesProviderMappingRepository seriesMappingRepository;
    @Autowired private CricketProviderMappingRepository mappingRepository;
    @Autowired private CricketDiscoveryCheckpointRepository checkpointRepository;
    @Autowired private CricketDiscrepancyRepository discrepancyRepository;
    @Autowired private CricketProviderMappingService mappingService;
    @Autowired private CricketConflictService conflictService;
    @Autowired private CricketTeamIdentityService teamIdentityService;
    @Autowired private CricketTeamRepository teamRepository;
    @Autowired private CricketTeamAliasRepository teamAliasRepository;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("Past scheduled fixtures reconcile COMPLETED, POSTPONED, still-NOT_STARTED overdue, and conflicting provider status with cache invalidation & SSE")
    void pastScheduledFixturesReconcileSafely() throws Exception {
        Instant fixedNow = Instant.parse("2026-12-15T06:00:00Z");
        OffsetDateTime pastKickoff = OffsetDateTime.parse("2025-01-01T04:15:00Z");

        CricketMatchEntity bbCompleted = insertMatch("p61-m-comp", "BIGBALLS", "bb-p61-comp", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "T20I", "T20I Cricket", "India vs Australia",
                "team-in-india-mens-senior", "team-au-australia-mens-senior", pastKickoff);
        CricketMatchEntity hlPostponed = insertMatch("p61-m-post", "HIGHLIGHTLY", "hl-p61-post", "HIGHLIGHTLY",
                "SCHEDULED", "NOT_STARTED", "T20", "India A in Nepal", "Nepal vs India A",
                "team-np-nepal-mens-senior", "team-in-india-mens-a", pastKickoff);
        CricketMatchEntity stillScheduled = insertMatch("p61-m-wait", "BIGBALLS", "bb-p61-wait", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "T20I", "T20I Cricket", "Oman vs UAE",
                null, null, pastKickoff);
        CricketMatchEntity conflictMerged = insertMatch("p61-m-conf", "BIGBALLS", "bb-p61-conf", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "T20I", "T20I Cricket", "Nepal vs India A",
                "team-np-nepal-mens-senior", "team-in-india-mens-a", pastKickoff);

        // Give conflictMerged BOTH BIGBALLS & HIGHLIGHTLY mappings
        insertProviderMapping("BIGBALLS", "bb-p61-comp", bbCompleted.getId());
        insertProviderMapping("HIGHLIGHTLY", "hl-p61-post", hlPostponed.getId());
        insertProviderMapping("BIGBALLS", "bb-p61-wait", stillScheduled.getId());
        insertProviderMapping("BIGBALLS", "bb-p61-conf", conflictMerged.getId());
        insertProviderMapping("HIGHLIGHTLY", "hl-p61-conf", conflictMerged.getId());

        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        HighlightlyCricketClient hlClient = mock(HighlightlyCricketClient.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        when(registry.highlightly()).thenReturn(hlClient);

        when(bbClient.fetchMatch("bb-p61-comp")).thenReturn(new BigBallsMatchDto(
                "bb-p61-comp", "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t1", "India", "IND", null), new TeamDto("t2", "Australia", "AUS", null),
                "2026-12-13T04:15:00Z", "finished", null, null, null));
        when(hlClient.fetchMatch("hl-p61-post")).thenReturn(new HighlightlyMatchDto(
                "hl-p61-post", "T20", "2026-12-13T04:15:00Z", "Postponed",
                new HighlightlyLeagueDto("lg-1", "India A in Nepal", "2026"),
                new TeamDto("1297", "Nepal", "NEP", null), new TeamDto("62477", "India A", "IND-A", null),
                null, new HighlightlyMatchStateDto(null, null, "Postponed")));
        when(bbClient.fetchMatch("bb-p61-wait")).thenReturn(new BigBallsMatchDto(
                "bb-p61-wait", "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t3", "Oman", "OMN", null), new TeamDto("t4", "UAE", "UAE", null),
                "2026-12-13T04:15:00Z", "scheduled", null, null, null));
        when(bbClient.fetchMatch("bb-p61-conf")).thenReturn(new BigBallsMatchDto(
                "bb-p61-conf", "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t5", "Nepal", "NEP", null), new TeamDto("t6", "India A", "INA", null),
                "2026-12-13T04:15:00Z", "scheduled", null, null, null));
        when(hlClient.fetchMatch("hl-p61-conf")).thenReturn(new HighlightlyMatchDto(
                "hl-p61-conf", "T20", "2026-12-13T04:15:00Z", "Postponed",
                new HighlightlyLeagueDto("lg-1", "India A in Nepal", "2026"),
                new TeamDto("1297", "Nepal", "NEP", null), new TeamDto("62477", "India A", "IND-A", null),
                null, new HighlightlyMatchStateDto(null, null, "Postponed")));

        CricketCacheService cacheService = new CricketCacheService(64);
        cacheService.get("read:matches:stale-key", Duration.ofMinutes(5), () -> "stale-val");
        long invalidationsBefore = cacheService.stats().invalidations();
        CricketChangePublisher changePublisher = mock(CricketChangePublisher.class);
        CricketDiscoveryCheckpointService cpService = new CricketDiscoveryCheckpointService(checkpointRepository);

        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mappingService, conflictService, mock(CricketProviderHealthService.class),
                cacheService, matchRepository, liveStateRepository, scorecardRepository,
                seriesRepository, standingRepository, playerRepository,
                objectMapper, CricketQuotaGuard.NO_OP, changePublisher, teamIdentityService,
                seriesMappingRepository, Runnable::run, Clock.fixed(fixedNow, ZoneOffset.UTC));
        refreshService.setCheckpointService(cpService);

        try {
            var report = refreshService.reconcileStaleScheduledMatches(
                    Duration.ofHours(2), Duration.ofMinutes(30), 5);

            assertThat(report.updatedFromProvider()).isGreaterThanOrEqualTo(2);
            assertThat(report.confirmedStillScheduled()).isGreaterThanOrEqualTo(1);
            assertThat(report.conflictsRecorded()).isGreaterThanOrEqualTo(1);

            assertThat(matchRepository.findById("p61-m-comp").orElseThrow().getStatus()).isEqualTo("COMPLETED");
            assertThat(matchRepository.findById("p61-m-post").orElseThrow().getStatus()).isEqualTo("POSTPONED");
            // Never infer COMPLETED from elapsed time when provider still says scheduled
            CricketMatchEntity stillEntity = matchRepository.findById("p61-m-wait").orElseThrow();
            assertThat(stillEntity.getStatus()).isEqualTo("SCHEDULED");
            CricketMatch stillModel = CricketModelMapper.toModel(stillEntity, objectMapper);
            assertThat(stillModel.overdue()).isTrue();

            // Conflicting provider statuses retain uncertainty & log discrepancy
            assertThat(matchRepository.findById("p61-m-conf").orElseThrow().getStatus()).isEqualTo("SCHEDULED");
            assertThat(discrepancyRepository.findByMatchIdOrderByRecordedAtDesc("p61-m-conf"))
                    .extracting("field").contains("status");

            // Cache invalidated & SSE updates published for status transitions
            assertThat(cacheService.stats().invalidations()).isGreaterThan(invalidationsBefore);
            assertThat(cacheService.get("read:matches:stale-key", Duration.ofMinutes(5), () -> "reloaded"))
                    .isEqualTo("reloaded");
            verify(changePublisher, atLeastOnce()).matchChanged(any(), any(), any(), any(), any());

            // Public GET exposes overdue=true transparently and never invokes providers
            mockMvc.perform(get("/api/v1/cricket/matches/p61-m-wait"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.match.overdue", is(true)))
                    .andExpect(jsonPath("$.data.match.status", is("SCHEDULED")));
            verify(bbClient, times(1)).fetchMatch("bb-p61-wait");
        } finally {
            refreshService.shutdown();
        }
    }

    @Test
    @DisplayName("Nepal in 'India A in Nepal' heals away from Nepal A, while duplicate Big Balls IDs and Highlightly POSTPONED stay separate with logged ambiguity")
    void nepalIdentityAndDuplicateBigBallsAmbiguityPreserved() {
        seedNepalTeamFixtures();
        var resolvedNepal = teamIdentityService.resolveTeam(CricketProvider.HIGHLIGHTLY,
                new TeamDto(null, "Nepal", "NEP", null), "India A in Nepal");
        assertThat(resolvedNepal.ageGroup()).isEqualTo("SENIOR");
        assertThat(resolvedNepal.canonicalName()).doesNotContain("A");

        OffsetDateTime kickoff = OffsetDateTime.parse("2098-12-13T04:15:00Z");
        CricketMatchEntity bb1 = insertMatch("p61-dup-bb1", "BIGBALLS", "bb-uid-1", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "T20I", "T20I Cricket", "Nepal vs India A",
                "team-np-nepal-mens-senior", "team-in-india-mens-a", kickoff);
        CricketMatchEntity bb2 = insertMatch("p61-dup-bb2", "BIGBALLS", "bb-uid-2", "BIGBALLS",
                "SCHEDULED", "NOT_STARTED", "T20I", "T20I Cricket", "Nepal vs India A",
                "team-np-nepal-mens-senior", "team-in-india-mens-a", kickoff);
        CricketMatchEntity hlPost = insertMatch("p61-dup-hl", "HIGHLIGHTLY", "hl-uid-1", "HIGHLIGHTLY",
                "POSTPONED", "COMPLETED", "T20", "India A in Nepal", "Nepal vs India A",
                "team-f85e5f2239edc4b0", "team-in-india-mens-a", kickoff);

        var report = mappingService.reconcileStoredMatches(kickoff.minusHours(2), kickoff.plusHours(2));
        assertThat(report.potentialDuplicatesRecorded()).isGreaterThanOrEqualTo(1);

        // Highlightly's Nepal healed out of team-f85e5f2239edc4b0 (Nepal A) into Nepal senior, and POSTPONED preserved
        CricketMatchEntity healedHl = matchRepository.findById(hlPost.getId()).orElseThrow();
        assertThat(healedHl.getHomeTeamId()).isEqualTo("team-np-nepal-mens-senior");
        assertThat(healedHl.getStatus()).isEqualTo("POSTPONED");

        // All three kept distinct without blind merge, and ambiguity + status conflicts recorded
        assertThat(matchRepository.findById(bb1.getId())).isPresent();
        assertThat(matchRepository.findById(bb2.getId())).isPresent();
        assertThat(discrepancyRepository.findAll().stream().map(d -> d.getField()))
                .contains("mapping", "status");
    }

    @Test
    @DisplayName("Completed scorecard recovery marks Highlightly-only UNAVAILABLE_ON_PROVIDER, respects Big Balls quota & cooldown, and keeps public GET provider-free")
    void scorecardRecoveryDeduplicationQuotaAndPublicGetIsolation() throws Exception {
        OffsetDateTime doneAt = OffsetDateTime.parse("2025-01-01T10:00:00Z");
        CricketMatchEntity hlOnly = insertMatch("p61-sc-hl", "HIGHLIGHTLY", "hl-sc-1", "HIGHLIGHTLY",
                "COMPLETED", "COMPLETED", "T20", "League", "Team X vs Team Y",
                null, null, doneAt);
        CricketMatchEntity bbMissing = insertMatch("p61-sc-bb", "BIGBALLS", "bb-sc-1", "BIGBALLS",
                "COMPLETED", "COMPLETED", "T20I", "T20I Cricket", "India vs Australia",
                "team-in-india-mens-senior", "team-au-australia-mens-senior", doneAt);
        CricketMatchEntity bbCooldown = insertMatch("p61-sc-cool", "BIGBALLS", "bb-sc-cool", "BIGBALLS",
                "COMPLETED", "COMPLETED", "T20I", "T20I Cricket", "Nepal vs India A",
                "team-np-nepal-mens-senior", "team-in-india-mens-a", doneAt);

        CricketScorecardEntity recentUnavail = new CricketScorecardEntity();
        recentUnavail.setMatchId(bbCooldown.getId());
        recentUnavail.setAvailability(CricketAvailability.UNAVAILABLE_ON_PROVIDER.toDbValue());
        recentUnavail.setInnings("[]");
        recentUnavail.setUpdatedAt(Instant.now());
        scorecardRepository.saveAndFlush(recentUnavail);

        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);

        when(bbClient.fetchScorecard("bb-sc-1")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-sc-1",
                List.of(new BigBallsInningsDto(1, "India", new TeamDto("1", "India", "IND", null),
                        List.of(new BigBallsBattingRowDto("p-1", "Rohit", 55, 32, 6, 3, "171.8", "caught", null)),
                        List.of(), "18.2", 180, 4, null, null, null)),
                new BigBallsScorecardMetaDto(true, "test", false)));

        CricketCacheService cacheService = new CricketCacheService(64);
        AtomicInteger quotaAllowed = new AtomicInteger(1);
        CricketQuotaGuard quotaGuard = new CricketQuotaGuard() {
            @Override public void acquire(CricketProvider provider, boolean priority) {}
            @Override public void recordSuccess(CricketProvider provider) {}
            @Override public void recordFailure(CricketProvider provider, boolean rateLimited) {}
            @Override public boolean hasNormalBudget(CricketProvider provider) {
                return quotaAllowed.getAndDecrement() > 0;
            }
        };

        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mappingService, conflictService, mock(CricketProviderHealthService.class),
                cacheService, matchRepository, liveStateRepository, scorecardRepository,
                seriesRepository, standingRepository, playerRepository,
                objectMapper, quotaGuard, CricketChangePublisher.NO_OP, teamIdentityService,
                seriesMappingRepository);
        CricketScorecardService scorecardService = new CricketScorecardService(
                matchRepository, scorecardRepository, mappingService, cacheService,
                refreshService, mock(CricketProviderHealthService.class), objectMapper);

        try {
            var recovery = refreshService.recoverCompletedScorecards(10);
            assertThat(recovery.markedHighlightlyUnavailable()).isGreaterThanOrEqualTo(1);
            assertThat(recovery.recoveredAvailable()).isGreaterThanOrEqualTo(1);

            // Highlightly-only marked UNAVAILABLE_ON_PROVIDER with 0 provider requests
            CricketScorecardEntity hlCard = scorecardRepository.findById("p61-sc-hl").orElseThrow();
            assertThat(hlCard.getAvailability()).isEqualTo("UNAVAILABLE_ON_PROVIDER");

            // Big Balls match recovered with null extras/FoW preserved cleanly
            CricketScorecardEntity bbCard = scorecardRepository.findById("p61-sc-bb").orElseThrow();
            assertThat(bbCard.getAvailability()).isEqualTo("AVAILABLE");

            // Unsupported cooldown match was NOT retried
            verify(bbClient, never()).fetchScorecard("bb-sc-cool");

            // Public GET /scorecard reads from DB without synchronous provider calls
            var getHl = scorecardService.getScorecard("p61-sc-hl");
            var getBb = scorecardService.getScorecard("p61-sc-bb");
            assertThat(getHl.data().availability()).isEqualTo(CricketAvailability.UNAVAILABLE_ON_PROVIDER);
            assertThat(getBb.data().availability()).isEqualTo(CricketAvailability.AVAILABLE);
            assertThat(getBb.data().innings().get(0).extras()).isNull();
            verify(bbClient, times(1)).fetchScorecard("bb-sc-1");
        } finally {
            refreshService.shutdown();
        }
    }

    /**
     * Seeds the cricket_teams / cricket_team_aliases rows that the Nepal / India A fixtures
     * reference, so match inserts satisfy fk_cricket_matches_home_team_id / away_team_id.
     */
    private void seedNepalTeamFixtures() {
        seedNepalSeniorTeam();
        seedNepalATeam();
        seedIndiaAMensTeam();
        saveTeamAliasIfAbsent("nepal", "Nepal", "team-np-nepal-mens-senior");
        saveTeamAliasIfAbsent("nepal a", "Nepal A", "team-f85e5f2239edc4b0");
        saveTeamAliasIfAbsent("india a", "India A", "team-in-india-mens-a");
    }

    private void seedNepalSeniorTeam() {
        if (!teamRepository.findById("team-np-nepal-mens-senior").isEmpty()) {
            return;
        }
        CricketTeamEntity nepalSenior = new CricketTeamEntity();
        nepalSenior.setId("team-np-nepal-mens-senior");
        nepalSenior.setCanonicalName("Nepal");
        nepalSenior.setNormalizedKey("nepal|MENS|SENIOR|INTERNATIONAL");
        nepalSenior.setShortName("NEP");
        nepalSenior.setCountryCode("NP");
        nepalSenior.setGender("MENS");
        nepalSenior.setAgeGroup("SENIOR");
        nepalSenior.setTeamScope("INTERNATIONAL");
        nepalSenior.setIndiaTeam(false);
        teamRepository.saveAndFlush(nepalSenior);
    }

    private void seedNepalATeam() {
        if (!teamRepository.findById("team-f85e5f2239edc4b0").isEmpty()) {
            return;
        }
        CricketTeamEntity nepalA = new CricketTeamEntity();
        nepalA.setId("team-f85e5f2239edc4b0");
        nepalA.setCanonicalName("Nepal A");
        nepalA.setNormalizedKey("nepal|UNKNOWN|A_TEAM|UNKNOWN");
        nepalA.setShortName("NEP-A");
        nepalA.setGender("UNKNOWN");
        nepalA.setAgeGroup("A_TEAM");
        nepalA.setTeamScope("UNKNOWN");
        nepalA.setIndiaTeam(false);
        teamRepository.saveAndFlush(nepalA);
    }

    private void seedIndiaAMensTeam() {
        if (!teamRepository.findById("team-in-india-mens-a").isEmpty()) {
            return;
        }
        CricketTeamEntity indiaAMens = new CricketTeamEntity();
        indiaAMens.setId("team-in-india-mens-a");
        indiaAMens.setCanonicalName("India A");
        indiaAMens.setNormalizedKey("india|MENS|A_TEAM|INTERNATIONAL");
        indiaAMens.setShortName("IND-A");
        indiaAMens.setCountryCode("IN");
        indiaAMens.setGender("MENS");
        indiaAMens.setAgeGroup("A_TEAM");
        indiaAMens.setTeamScope("INTERNATIONAL");
        indiaAMens.setIndiaTeam(true);
        teamRepository.saveAndFlush(indiaAMens);
    }

    private void saveTeamAliasIfAbsent(String aliasKey, String rawAlias, String teamId) {
        if (teamAliasRepository.findById(aliasKey).isPresent()) {
            return;
        }
        CricketTeamAliasEntity alias = new CricketTeamAliasEntity();
        alias.setAliasKey(aliasKey);
        alias.setRawAlias(rawAlias);
        alias.setTeamId(teamId);
        alias.setAliasSource("SEED");
        teamAliasRepository.saveAndFlush(alias);
    }

    private CricketMatchEntity insertMatch(String id, String provider, String providerId, String primaryProvider,
                                           String status, String phase, String format, String series, String headline,
                                           String homeTeamId, String awayTeamId, OffsetDateTime scheduledAt) {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider(provider);
        e.setProviderId(providerId);
        e.setPrimaryProvider(primaryProvider);
        e.setStatus(status);
        e.setMatchPhase(phase);
        e.setFormat(format);
        e.setSeries(series);
        e.setHeadline(headline);
        String[] parts = headline.split(" vs ");
        try {
            e.setTeams(objectMapper.writeValueAsString(List.of(
                    new TeamRef(parts[0], null, null),
                    new TeamRef(parts.length > 1 ? parts[1] : "Opponent", null, null))));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        e.setHomeTeamId(homeTeamId);
        e.setAwayTeamId(awayTeamId);
        e.setScheduledAt(scheduledAt);
        e.setUpdatedAt(Instant.now());
        return matchRepository.saveAndFlush(e);
    }

    private void insertProviderMapping(String provider, String providerId, String internalId) {
        CricketProviderMappingEntity map = new CricketProviderMappingEntity();
        map.setProvider(provider);
        map.setProviderId(providerId);
        map.setInternalId(internalId);
        map.setConfidence(1.0);
        mappingRepository.saveAndFlush(map);
    }
}
