package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.quota.CricketQuotaProperties;
import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import com.earthpulse.api.cricket.repository.CricketHighlightRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketDiscoveryCheckpointService;
import com.earthpulse.api.cricket.service.CricketMatchRefreshService;
import com.earthpulse.api.cricket.service.CricketPlayerReadService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.CricketSeriesReadService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Opt-in Phase 6 controlled end-to-end live-provider & database completeness
 * verification. Never executes during default builds unless
 * {@code CRICKET_PHASE6_LIVE_VERIFY=true} is explicitly supplied. Never logs
 * or prints API keys.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "CRICKET_PHASE6_LIVE_VERIFY", matches = "true")
class CricketPhase6LiveValidationTest {

    @Autowired private CricketDataService dataService;
    @Autowired private CricketMatchRefreshService refreshService;
    @Autowired private CricketPlayerReadService playerReadService;
    @Autowired private CricketSeriesReadService seriesReadService;
    @Autowired private CricketDiscoveryCheckpointService checkpointService;
    @Autowired private CricketDiscoveryCheckpointRepository checkpointRepository;
    @Autowired private CricketProviderRegistry registry;
    @Autowired private CricketUsageRepository usageRepository;
    @Autowired private CricketQuotaProperties quotaProperties;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketSeriesProviderMappingRepository seriesMappingRepository;
    @Autowired private CricketPlayerProviderMappingRepository playerMappingRepository;
    @Autowired private CricketHighlightRepository highlightRepository;
    @Autowired private CricketCacheService cacheService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("Phase 6 E2E: Controlled discovery, quota accounting, identity/duplicates, scorecards, players, series/standings, and public read isolation")
    void endToEndLiveProviderAndDataCompletenessVerification() throws Exception {
        LocalDate utcDay = LocalDate.now(ZoneOffset.UTC);
        UsageSnapshot startUsage = snapshot(utcDay);

        // ------------------------------------------------------------------
        // 1. Controlled discovery verification (live, upcoming win 0+1, completed, series, reconciliation)
        // ------------------------------------------------------------------
        UsageSnapshot beforeDiscovery = snapshot(utcDay);
        CricketDataService.LiveRefreshResult liveRes = dataService.refreshLiveSnapshot(20);
        CricketDataService.FixtureRefreshResult upcoming0 = dataService.refreshUpcomingDiscovery(50, 0, true, true);
        CricketDataService.FixtureRefreshResult upcoming1 = dataService.refreshUpcomingDiscovery(50, 1, true, false);
        CricketDataService.FixtureRefreshResult completedRes = dataService.refreshCompletedFixtures(50, true, false);
        CricketDataService.FixtureRefreshResult seriesRes = dataService.refreshSeriesCatalogue(50, 0, true, true);
        CricketProviderMappingService.ReconciliationReport reconcileRes = dataService.reconcileRecentMatches();
        UsageSnapshot afterDiscovery = snapshot(utcDay);

        // Exercise checkpoint persistence + recovery
        checkpointService.saveScheduleCheckpoint("sched:upcoming", 2, Instant.now().plusSeconds(120),
                Instant.now(), CricketDiscoveryCheckpointService.STATUS_OK, null);
        assertThat(checkpointRepository.findById("sched:upcoming"))
                .isPresent()
                .get()
                .extracting(cp -> cp.getCursorValue())
                .isEqualTo(2);

        // ------------------------------------------------------------------
        // 2. Canonical identity, India sub-categories, IST windows & duplicate audit
        // ------------------------------------------------------------------
        List<Map<String, Object>> byProvider = jdbcTemplate.queryForList("""
                SELECT provider, count(*) AS cnt
                FROM cricket_matches GROUP BY provider ORDER BY provider
                """);
        List<Map<String, Object>> byStatus = jdbcTemplate.queryForList("""
                SELECT status, count(*) AS cnt
                FROM cricket_matches GROUP BY status ORDER BY 2 DESC, 1
                """);
        List<Map<String, Object>> byFormat = jdbcTemplate.queryForList("""
                SELECT COALESCE(format, '<NULL>') AS format, count(*) AS cnt
                FROM cricket_matches GROUP BY 1 ORDER BY 2 DESC, 1
                """);
        List<Map<String, Object>> byIndiaCategory = jdbcTemplate.queryForList("""
                SELECT COALESCE(india_category, '<NON_INDIA>') AS india_category, is_india_match, count(*) AS cnt
                FROM cricket_matches GROUP BY 1, 2 ORDER BY 3 DESC, 1
                """);
        List<Map<String, Object>> byIstWindow = jdbcTemplate.queryForList("""
                SELECT CASE
                         WHEN scheduled_at IS NULL THEN 'UNSCHEDULED'
                         WHEN (scheduled_at AT TIME ZONE 'Asia/Kolkata')::date < (now() AT TIME ZONE 'Asia/Kolkata')::date THEN 'PAST_IST'
                         WHEN (scheduled_at AT TIME ZONE 'Asia/Kolkata')::date = (now() AT TIME ZONE 'Asia/Kolkata')::date THEN 'TODAY_IST'
                         WHEN (scheduled_at AT TIME ZONE 'Asia/Kolkata')::date = ((now() AT TIME ZONE 'Asia/Kolkata')::date + 1) THEN 'TOMORROW_IST'
                         WHEN (scheduled_at AT TIME ZONE 'Asia/Kolkata')::date <= ((now() AT TIME ZONE 'Asia/Kolkata')::date + 7) THEN 'NEXT_7D_IST'
                         ELSE 'FUTURE_GT_7D_IST'
                       END AS ist_window,
                       count(*) AS cnt
                FROM cricket_matches GROUP BY 1 ORDER BY 2 DESC
                """);
        Integer multiProviderCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT internal_id FROM cricket_provider_mappings
                    GROUP BY internal_id HAVING count(DISTINCT provider) > 1
                ) t
                """, Integer.class);
        Integer singleProviderCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT internal_id FROM cricket_provider_mappings
                    GROUP BY internal_id HAVING count(DISTINCT provider) = 1
                ) t
                """, Integer.class);
        List<Map<String, Object>> duplicateCandidateClusters = jdbcTemplate.queryForList("""
                SELECT COALESCE(home_team_id, lower(headline)) AS team_a,
                       COALESCE(away_team_id, '') AS team_b,
                       (scheduled_at AT TIME ZONE 'Asia/Kolkata')::date AS ist_date,
                       count(*) AS cluster_size,
                       count(DISTINCT provider) AS distinct_providers
                FROM cricket_matches
                WHERE scheduled_at IS NOT NULL
                GROUP BY 1, 2, 3
                HAVING count(*) > 1
                ORDER BY 4 DESC, 3 DESC
                LIMIT 25
                """);
        Integer mappingDiscrepancies = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_discrepancies WHERE field = 'mapping'", Integer.class);
        Integer distinctTeamMappings = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_team_provider_mappings", Integer.class);
        Integer distinctSeriesMappings = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_series_provider_mappings", Integer.class);

        // ------------------------------------------------------------------
        // 3. Scorecard & Player E2E Validation against real Big Balls matches
        // ------------------------------------------------------------------
        List<CricketMatchEntity> completedBigBalls = matchRepository.findByStatusOrderByScheduledAtAsc("COMPLETED")
                .stream()
                .filter(m -> "BIGBALLS".equalsIgnoreCase(m.getProvider()) && m.getProviderId() != null)
                .limit(5)
                .toList();

        UsageSnapshot beforeScorecards = snapshot(utcDay);
        BigBallsCricketClient bbClient = registry.isConfigured(CricketProvider.BIGBALLS) ? registry.bigBalls() : null;
        int checkedScorecards = 0;
        int availableScorecards = 0;
        String firstPlayerId = null;
        StringBuilder scorecardEvidence = new StringBuilder();

        for (CricketMatchEntity match : completedBigBalls) {
            if (checkedScorecards >= 3 || bbClient == null) {
                break;
            }
            checkedScorecards++;
            try {
                BigBallsScorecardResponseDto rawDto = bbClient.fetchScorecard(match.getProviderId());
                var synced = refreshService.refreshScorecard(match.getId());
                CricketScorecard card = synced.value();
                int rawInnings = rawDto.innings() == null ? 0 : rawDto.innings().size();
                int storedInnings = card.innings() == null ? 0 : card.innings().size();
                assertThat(storedInnings).isEqualTo(rawInnings);
                if (card.availability() == CricketAvailability.AVAILABLE && !card.innings().isEmpty()) {
                    availableScorecards++;
                }
                if (firstPlayerId == null && rawDto.innings() != null) {
                    firstPlayerId = rawDto.innings().stream()
                            .filter(i -> i.batting() != null)
                            .flatMap(i -> i.batting().stream())
                            .map(b -> b.playerId())
                            .filter(id -> id != null && !id.isBlank())
                            .findFirst()
                            .orElse(null);
                }
                CricketInnings firstStoredInnings = storedInnings > 0 ? card.innings().get(0) : null;
                boolean extrasNullWhenMissing = rawInnings == 0
                        || (rawDto.innings().get(0).extras() == null && firstStoredInnings != null && firstStoredInnings.extras() == null)
                        || (rawDto.innings().get(0).extras() != null);
                boolean fowNullWhenMissing = rawInnings == 0
                        || (rawDto.innings().get(0).fallOfWickets() == null && firstStoredInnings != null && firstStoredInnings.fallOfWickets() == null)
                        || (rawDto.innings().get(0).fallOfWickets() != null);
                assertThat(extrasNullWhenMissing).isTrue();
                assertThat(fowNullWhenMissing).isTrue();
                scorecardEvidence.append(String.format(
                        "[match=%s headline='%s' availability=%s rawInnings=%d storedInnings=%d bat0=%d bowl0=%d fow0=%s] ",
                        match.getId(), match.getHeadline(), card.availability(), rawInnings, storedInnings,
                        firstStoredInnings != null && firstStoredInnings.batting() != null ? firstStoredInnings.batting().size() : 0,
                        firstStoredInnings != null && firstStoredInnings.bowling() != null ? firstStoredInnings.bowling().size() : 0,
                        firstStoredInnings != null && firstStoredInnings.fallOfWickets() != null ? firstStoredInnings.fallOfWickets().size() : "null"));
            } catch (CricketProviderException e) {
                scorecardEvidence.append(String.format("[match=%s err=%d:%s] ",
                        match.getId(), e.getHttpStatus(), e.getMessage()));
            }
        }
        UsageSnapshot afterScorecards = snapshot(utcDay);

        // Verify public GET does not increment provider quota synchronously
        if (!completedBigBalls.isEmpty()) {
            cacheService.clear();
            String checkId = completedBigBalls.get(0).getId();
            UsageSnapshot beforePublicGet = snapshot(utcDay);
            mockMvc.perform(get("/api/v1/cricket/matches/" + checkId)).andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/cricket/matches/" + checkId + "/scorecard")).andExpect(status().isOk());
            Thread.sleep(250);
            UsageSnapshot afterPublicGet = snapshot(utcDay);
            assertThat(afterPublicGet.bbRequests() - beforePublicGet.bbRequests())
                    .as("Public cached/DB match+scorecard GETs must stay zero-blocking or bounded background only")
                    .isLessThanOrEqualTo(1);
        }

        // Player validation (real BigBalls player ID from scorecard if found, else inspect provider capability)
        String playerReport = "NOT_TESTED_NO_PLAYER_ID";
        if (firstPlayerId != null) {
            try {
                var playerSync = refreshService.refreshPlayer(firstPlayerId, CricketProvider.BIGBALLS);
                CricketPlayer model = playerSync.value();
                var cachedRead = playerReadService.getPlayer(firstPlayerId, CricketProvider.BIGBALLS);
                assertThat(cachedRead.data().id()).isEqualTo(model.id());
                long mappedRows = playerMappingRepository.findByPlayerId(model.id()).size();
                playerReport = String.format("OK id=%s name='%s' mappings=%d summaryGroups=%d",
                        model.id(), model.name(), mappedRows, model.summary() != null ? model.summary().size() : 0);
            } catch (CricketProviderException e) {
                playerReport = "PROVIDER_STATUS_" + e.getHttpStatus() + "_" + e.getMessage();
            }
        }

        // ------------------------------------------------------------------
        // 4. Series and Standings E2E Verification (Highlights feature removed; historical table retained)
        // ------------------------------------------------------------------
        UsageSnapshot beforeDatasets = snapshot(utcDay);
        String standingsStatus = "NO_HIGHLIGHTLY_LEAGUE_MAPPING";
        var hlSeriesMapping = seriesMappingRepository.findAll().stream()
                .filter(m -> "HIGHLIGHTLY".equalsIgnoreCase(m.getProvider()))
                .findFirst();
        if (hlSeriesMapping.isPresent()) {
            String leagueId = hlSeriesMapping.get().getProviderSeriesId();
            int season = LocalDate.now(ZoneOffset.UTC).getYear();
            var stOutcome = refreshService.refreshStandings(leagueId, season);
            var stRead = seriesReadService.getStandings(leagueId, season);
            CricketStanding standing = stRead.data();
            standingsStatus = String.format("LEAGUE=%s GROUPS=%d DEGRADED=%s FRESHNESS=%s AVAILABILITY=%s UNAVAILABLE=%s",
                    leagueId, standing.standings() != null ? standing.standings().size() : 0,
                    stRead.dataStatus().degraded(), stRead.dataStatus().dataFreshness(),
                    stRead.dataStatus().availability(), stOutcome.unavailableProviders());
        }
        UsageSnapshot afterDatasets = snapshot(utcDay);
        UsageSnapshot endUsage = snapshot(utcDay);

        // Enforce budgets strictly
        assertThat(endUsage.bbRequests()).isLessThanOrEqualTo(quotaProperties.getDailyBudget(CricketProvider.BIGBALLS));
        assertThat(endUsage.hlRequests()).isLessThanOrEqualTo(quotaProperties.getDailyBudget(CricketProvider.HIGHLIGHTLY));

        System.out.println("=== PHASE6_E2E_LIVE_VALIDATION_REPORT ===");
        System.out.println("QUOTA_START BB=" + startUsage.bbRequests() + "/" + quotaProperties.getDailyBudget(CricketProvider.BIGBALLS)
                + " HL=" + startUsage.hlRequests() + "/" + quotaProperties.getDailyBudget(CricketProvider.HIGHLIGHTLY));
        System.out.println("QUOTA_DISCOVERY_DELTA BB=" + (afterDiscovery.bbRequests() - beforeDiscovery.bbRequests())
                + " HL=" + (afterDiscovery.hlRequests() - beforeDiscovery.hlRequests()));
        System.out.println("QUOTA_SCORECARD_DELTA BB=" + (afterScorecards.bbRequests() - beforeScorecards.bbRequests()));
        System.out.println("QUOTA_DATASETS_DELTA BB=" + (afterDatasets.bbRequests() - beforeDatasets.bbRequests())
                + " HL=" + (afterDatasets.hlRequests() - beforeDatasets.hlRequests()));
        System.out.println("QUOTA_END BB=" + endUsage.bbRequests() + " HL=" + endUsage.hlRequests());
        System.out.println("DISCOVERY liveFresh=" + liveRes.snapshotAvailable()
                + " up0Fresh=" + upcoming0.fresh() + " up1Fresh=" + upcoming1.fresh()
                + " completedFresh=" + completedRes.fresh() + " seriesFresh=" + seriesRes.fresh()
                + " reconcile=" + reconcileRes);
        System.out.println("MATCHES_BY_PROVIDER=" + byProvider);
        System.out.println("MATCHES_BY_STATUS=" + byStatus);
        System.out.println("MATCHES_BY_FORMAT=" + byFormat);
        System.out.println("MATCHES_BY_INDIA_CATEGORY=" + byIndiaCategory);
        System.out.println("MATCHES_BY_IST_WINDOW=" + byIstWindow);
        System.out.println("MAPPINGS mergedMultiProvider=" + multiProviderCount
                + " singleProvider=" + singleProviderCount
                + " mappingDiscrepancies=" + mappingDiscrepancies
                + " teamMappings=" + distinctTeamMappings
                + " seriesMappings=" + distinctSeriesMappings
                + " seriesTotal=" + seriesRepository.count());
        System.out.println("DUPLICATE_CANDIDATE_CLUSTERS=" + duplicateCandidateClusters);
        System.out.println("SCORECARD_EVIDENCE checked=" + checkedScorecards
                + " available=" + availableScorecards + " details=" + scorecardEvidence);
        System.out.println("PLAYER_EVIDENCE " + playerReport);
        System.out.println("HISTORICAL_HIGHLIGHTS_PRESERVED storedCount=" + highlightRepository.count());
        System.out.println("STANDINGS_EVIDENCE " + standingsStatus);
        System.out.println("=== END PHASE6_E2E_LIVE_VALIDATION_REPORT ===");
    }

    private UsageSnapshot snapshot(LocalDate utcDay) {
        int bbReq = 0, hlReq = 0;
        for (CricketUsageRepository.UsageRow row : usageRepository.findByDay(utcDay)) {
            if ("BIGBALLS".equals(row.provider())) bbReq = row.requestCount();
            if ("HIGHLIGHTLY".equals(row.provider())) hlReq = row.requestCount();
        }
        return new UsageSnapshot(bbReq, hlReq);
    }

    private record UsageSnapshot(int bbRequests, int hlRequests) {}
}
