package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.quota.CricketQuotaProperties;
import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in Phase 3 controlled real-provider discovery verification.
 * Skipped unless {@code CRICKET_PHASE3_LIVE_VERIFY=true} is set so normal
 * test runs never spend Big Balls or Highlightly quota.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CRICKET_PHASE3_LIVE_VERIFY", matches = "true")
class CricketPhase3LiveDiscoveryVerificationTest {

    @Autowired private CricketDataService dataService;
    @Autowired private CricketUsageRepository usageRepository;
    @Autowired private CricketQuotaProperties quotaProperties;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("Controlled Phase 3 live discovery validates BigBalls + Highlightly fixtures, India categories, cross-provider merges, and quota budgets")
    void controlledLiveDiscoveryAndCoverageReport() {
        LocalDate utcDay = LocalDate.now(ZoneOffset.UTC);
        int bbBefore = usageCount(CricketProvider.BIGBALLS.name(), utcDay);
        int hlBefore = usageCount(CricketProvider.HIGHLIGHTLY.name(), utcDay);

        CricketDataService.FixtureRefreshResult upcoming = dataService.refreshUpcomingDiscovery(50, 0, true, true);
        CricketDataService.FixtureRefreshResult completed = dataService.refreshCompletedFixtures(50, true, false);
        CricketDataService.FixtureRefreshResult series = dataService.refreshSeriesCatalogue(50, 0, true, true);
        CricketProviderMappingService.ReconciliationReport reconciled = dataService.reconcileRecentMatches();

        int bbAfter = usageCount(CricketProvider.BIGBALLS.name(), utcDay);
        int hlAfter = usageCount(CricketProvider.HIGHLIGHTLY.name(), utcDay);

        assertThat(bbAfter - bbBefore).isLessThanOrEqualTo(quotaProperties.getDailyBudget(CricketProvider.BIGBALLS));
        assertThat(hlAfter - hlBefore).isLessThanOrEqualTo(quotaProperties.getDailyBudget(CricketProvider.HIGHLIGHTLY));
        assertThat(upcoming.fresh() || completed.fresh() || series.fresh()).isTrue();

        List<Map<String, Object>> byProvider = jdbcTemplate.queryForList("""
                SELECT provider, count(*) AS match_count,
                       sum(CASE WHEN status = 'SCHEDULED' THEN 1 ELSE 0 END) AS scheduled_cnt,
                       sum(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END) AS completed_cnt,
                       sum(CASE WHEN status IN ('LIVE','INNINGS_BREAK','DELAYED','INTERRUPTED','STUMPS') THEN 1 ELSE 0 END) AS active_cnt
                FROM cricket_matches
                GROUP BY provider
                ORDER BY provider
                """);
        List<Map<String, Object>> indiaCategories = jdbcTemplate.queryForList("""
                SELECT COALESCE(india_category, '<NON_INDIA>') AS india_category,
                       COALESCE(scope, '<NULL>') AS scope,
                       COALESCE(category, '<NULL>') AS category,
                       count(*) AS cnt
                FROM cricket_matches
                GROUP BY 1, 2, 3
                ORDER BY cnt DESC, 1, 2
                """);
        Integer mergedCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT internal_id
                    FROM cricket_provider_mappings
                    GROUP BY internal_id
                    HAVING count(DISTINCT provider) > 1
                ) m
                """, Integer.class);
        Integer singleProviderCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT internal_id
                    FROM cricket_provider_mappings
                    GROUP BY internal_id
                    HAVING count(DISTINCT provider) = 1
                ) m
                """, Integer.class);
        Integer mappingAmbiguities = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM cricket_discrepancies WHERE field = 'mapping'", Integer.class);
        List<Map<String, Object>> sampleIndiaFixtures = jdbcTemplate.queryForList("""
                SELECT provider, status, india_category, headline, series, scheduled_at
                FROM cricket_matches
                WHERE is_india_match = TRUE
                ORDER BY scheduled_at DESC NULLS LAST
                LIMIT 20
                """);

        System.out.println("=== PHASE3_LIVE_VERIFICATION_REPORT ===");
        System.out.println("UPCOMING_FRESH=" + upcoming.fresh() + " UNAVAILABLE=" + upcoming.unavailableProviders());
        System.out.println("COMPLETED_FRESH=" + completed.fresh() + " UNAVAILABLE=" + completed.unavailableProviders());
        System.out.println("SERIES_FRESH=" + series.fresh() + " UNAVAILABLE=" + series.unavailableProviders());
        System.out.println("RECONCILED=" + reconciled);
        System.out.println("QUOTA_BIGBALLS_DELTA=" + (bbAfter - bbBefore) + " TOTAL_TODAY=" + bbAfter + "/" + quotaProperties.getDailyBudget(CricketProvider.BIGBALLS));
        System.out.println("QUOTA_HIGHLIGHTLY_DELTA=" + (hlAfter - hlBefore) + " TOTAL_TODAY=" + hlAfter + "/" + quotaProperties.getDailyBudget(CricketProvider.HIGHLIGHTLY));
        System.out.println("BY_PROVIDER=" + byProvider);
        System.out.println("INDIA_AND_SCOPE_BREAKDOWN=" + indiaCategories);
        System.out.println("CROSS_PROVIDER_MERGED_MATCHES=" + mergedCount);
        System.out.println("SINGLE_PROVIDER_UNMATCHED_MATCHES=" + singleProviderCount);
        System.out.println("MAPPING_AMBIGUITY_DISCREPANCIES=" + mappingAmbiguities);
        System.out.println("SAMPLE_INDIA_FIXTURES=" + sampleIndiaFixtures);
    }

    private int usageCount(String provider, LocalDate utcDay) {
        return usageRepository.findByDay(utcDay).stream()
                .filter(row -> provider.equals(row.provider()))
                .mapToInt(CricketUsageRepository.UsageRow::requestCount)
                .findFirst()
                .orElse(0);
    }
}
