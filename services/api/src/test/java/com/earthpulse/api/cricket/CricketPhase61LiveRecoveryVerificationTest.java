package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.quota.CricketQuotaProperties;
import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Controlled local-only Phase 6.1 execution against live providers to verify
 * overdue scheduled match reconciliation, Nepal vs India A duplicate/status
 * ambiguity audit, and completed scorecard recovery.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CRICKET_PHASE61_LIVE_VERIFY", matches = "true")
class CricketPhase61LiveRecoveryVerificationTest {

    @Autowired private CricketDataService dataService;
    @Autowired private CricketUsageRepository usageRepository;
    @Autowired private CricketQuotaProperties quotaProperties;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketDiscrepancyRepository discrepancyRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("Phase 6.1 controlled live reconciliation & scorecard recovery on local PostgreSQL")
    void runControlledPhase61Recovery() {
        LocalDate utcDay = LocalDate.now(ZoneOffset.UTC);
        int bbBefore = usage(utcDay, CricketProvider.BIGBALLS);
        int hlBefore = usage(utcDay, CricketProvider.HIGHLIGHTLY);

        Integer overdueBefore = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_matches WHERE status = 'SCHEDULED' AND scheduled_at < now() - interval '2 hours'",
                Integer.class);
        Integer completedMissingBefore = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_matches m LEFT JOIN cricket_scorecards s ON s.match_id = m.id WHERE m.status = 'COMPLETED' AND s.match_id IS NULL",
                Integer.class);

        CricketProviderMappingService.ReconciliationReport identityReport = dataService.reconcileRecentMatches();
        var staleReport = dataService.reconcileStaleScheduledMatches(
                Duration.ofHours(2), Duration.ofMinutes(30), 25);
        var scorecardReport = dataService.recoverCompletedScorecards(12);

        int bbAfter = usage(utcDay, CricketProvider.BIGBALLS);
        int hlAfter = usage(utcDay, CricketProvider.HIGHLIGHTLY);

        Integer overdueAfter = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_matches WHERE status = 'SCHEDULED' AND scheduled_at < now() - interval '2 hours'",
                Integer.class);
        List<Map<String, Object>> nepalRows = jdbcTemplate.queryForList(
                "SELECT id, provider, provider_id, status, format, home_team_id, away_team_id, series FROM cricket_matches WHERE lower(headline) LIKE '%nepal%india a%'");
        List<Map<String, Object>> scorecardBreakdown = jdbcTemplate.queryForList(
                "SELECT availability, count(*) FROM cricket_scorecards GROUP BY availability ORDER BY 2 DESC");

        assertThat(bbAfter).isLessThanOrEqualTo(quotaProperties.getDailyBudget(CricketProvider.BIGBALLS));
        assertThat(hlAfter).isLessThanOrEqualTo(quotaProperties.getDailyBudget(CricketProvider.HIGHLIGHTLY));

        System.out.println("=== PHASE61_LIVE_RECOVERY_REPORT ===");
        System.out.println("QUOTA_BEFORE BB=" + bbBefore + " HL=" + hlBefore);
        System.out.println("QUOTA_DELTA BB=" + (bbAfter - bbBefore) + " HL=" + (hlAfter - hlBefore));
        System.out.println("QUOTA_AFTER BB=" + bbAfter + "/" + quotaProperties.getDailyBudget(CricketProvider.BIGBALLS)
                + " HL=" + hlAfter + "/" + quotaProperties.getDailyBudget(CricketProvider.HIGHLIGHTLY));
        System.out.println("IDENTITY_REPORT=" + identityReport);
        System.out.println("STALE_RECONCILIATION_REPORT=" + staleReport
                + " overdueBefore=" + overdueBefore + " overdueAfter=" + overdueAfter);
        System.out.println("SCORECARD_RECOVERY_REPORT=" + scorecardReport
                + " completedMissingRowBefore=" + completedMissingBefore
                + " scorecardBreakdownAfter=" + scorecardBreakdown);
        System.out.println("NEPAL_INDIA_A_AFTER=" + nepalRows);
        System.out.println("DISCREPANCIES_TOTAL=" + discrepancyRepository.count());
        System.out.println("=== END PHASE61_LIVE_RECOVERY_REPORT ===");
    }

    private int usage(LocalDate day, CricketProvider provider) {
        return usageRepository.findByDay(day).stream()
                .filter(r -> provider.name().equals(r.provider()))
                .mapToInt(CricketUsageRepository.UsageRow::requestCount)
                .findFirst().orElse(0);
    }
}
