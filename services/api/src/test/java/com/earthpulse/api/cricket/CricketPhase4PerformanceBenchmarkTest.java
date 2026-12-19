package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.quota.CricketQuotaService;
import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketMatchReadService;
import com.earthpulse.api.cricket.service.CricketMatchRefreshService;
import com.earthpulse.api.cricket.service.CricketProviderHealthService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Local Phase 4 database, cache, concurrency, two-instance coherence, and
 * slow/outage endpoint benchmark against local PostgreSQL. Opt-in via
 * {@code CRICKET_PHASE4_BENCHMARK=true}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "CRICKET_PHASE4_BENCHMARK", matches = "true")
class CricketPhase4PerformanceBenchmarkTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketLiveStateRepository liveStateRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketCacheService cacheService;
    @Autowired private CricketProviderHealthService healthService;
    @Autowired private CricketUsageRepository usageRepository;
    @Autowired private CricketQuotaService quotaService;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private CricketProviderRegistry registry;
    @MockBean private BigBallsCricketClient bigBallsClient;
    @MockBean private HighlightlyCricketClient highlightlyClient;

    @Test
    @DisplayName("Measure DB queries, EXPLAIN ANALYZE, cache hits/misses, endpoint p50/p95, concurrency, and multi-instance coherence")
    void runPhase4BenchmarkSuite() throws Exception {
        // Configure simulated slow/unavailable upstream providers (2.5s delay + exception)
        when(registry.hasAnyProvider()).thenReturn(true);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bigBallsClient);
        when(registry.highlightly()).thenReturn(highlightlyClient);
        lenient().when(bigBallsClient.fetchLiveScores(anyInt())).thenAnswer(inv -> slowFail());
        lenient().when(bigBallsClient.fetchMatches(anyInt())).thenAnswer(inv -> slowFail());
        lenient().when(bigBallsClient.fetchMatchesByDate(anyString(), anyInt())).thenAnswer(inv -> slowFail());
        lenient().when(bigBallsClient.fetchMatch(anyString())).thenAnswer(inv -> slowFail());
        lenient().when(bigBallsClient.fetchState(anyString())).thenAnswer(inv -> slowFail());
        lenient().when(bigBallsClient.fetchScorecard(anyString())).thenAnswer(inv -> slowFail());
        lenient().when(bigBallsClient.fetchSeries(anyInt())).thenAnswer(inv -> slowFail());
        lenient().when(highlightlyClient.fetchMatches(anyString(), anyInt(), anyInt())).thenAnswer(inv -> slowFail());

        LocalDate today = quotaService.today();
        int bbBefore = usageCount(today, "BIGBALLS");
        int hlBefore = usageCount(today, "HIGHLIGHTLY");

        String sampleMatchId = matchRepository.findAllByOrderByScheduledAtAsc().stream()
                .map(CricketMatchEntity::getId)
                .findFirst()
                .orElseThrow();
        String sampleCardMatchId = scorecardRepository.findAll().stream()
                .map(CricketScorecardEntity::getMatchId)
                .findFirst()
                .orElse(sampleMatchId);

        // 1. Legacy full-table load vs Phase 4 indexed SQL projection benchmark
        long[] legacyLoadMs = measureNanos(20, () -> {
            matchRepository.findAllByOrderByScheduledAtAsc();
            return null;
        });
        long[] sqlListMs = measureNanos(20, () -> {
            matchRepository.queryMatches(CricketMatchStatus.SCHEDULED,
                    new CricketMatchFilter(null, null, null, null, null, null, null, true, null, "Asia/Kolkata", 0),
                    20);
            return null;
        });
        long[] sqlCompMs = measureNanos(20, () -> {
            matchRepository.aggregateCompetitions(25);
            return null;
        });

        List<String> explainFiltered = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, scheduled_at
                FROM cricket_matches
                WHERE is_india_match = TRUE AND status = 'SCHEDULED'
                ORDER BY scheduled_at ASC NULLS LAST, id ASC
                LIMIT 20
                """, String.class);

        // 2. Cold (cache cleared) vs Warm HTTP endpoint p50 / p95 latencies (each path repeated 40x)
        cacheService.clear();
        long coldMatchListMs = timeHttp("/api/v1/cricket/matches?status=SCHEDULED&limit=20&indiaOnly=true");
        long coldDetailMs = timeHttp("/api/v1/cricket/matches/" + sampleMatchId);
        long coldScorecardMs = timeHttp("/api/v1/cricket/matches/" + sampleCardMatchId + "/scorecard");
        long coldCompetitionsMs = timeHttp("/api/v1/cricket/competitions?limit=25");

        long[] warmMatchList = measureHttpNanos(40, "/api/v1/cricket/matches?status=SCHEDULED&limit=20&indiaOnly=true");
        long[] warmLive = measureHttpNanos(40, "/api/v1/cricket/live?limit=10");
        long[] warmDetail = measureHttpNanos(40, "/api/v1/cricket/matches/" + sampleMatchId);
        long[] warmScorecard = measureHttpNanos(40, "/api/v1/cricket/matches/" + sampleCardMatchId + "/scorecard");
        long[] warmCompetitions = measureHttpNanos(40, "/api/v1/cricket/competitions?limit=25");
        long[] warmSeries = measureHttpNanos(40, "/api/v1/cricket/series?limit=20");
        long[] warmStandings = measureHttpNanos(40, "/api/v1/cricket/standings?leagueId=ipl-2026&season=2026");
        long[] warmHighlights = measureHttpNanos(40, "/api/v1/cricket/highlights?limit=20");

        CricketCacheService.CacheStats cacheStatsAfterWarm = cacheService.stats();

        // 3. Concurrent visitor load under slow/unavailable provider (24 threads x 120 requests)
        ExecutorService pool = Executors.newFixedThreadPool(24);
        List<Callable<Long>> tasks = new ArrayList<>();
        List<String> endpoints = List.of(
                "/api/v1/cricket/matches?status=SCHEDULED&limit=20",
                "/api/v1/cricket/live?limit=10",
                "/api/v1/cricket/matches/" + sampleMatchId,
                "/api/v1/cricket/matches/" + sampleCardMatchId + "/scorecard",
                "/api/v1/cricket/competitions?limit=20",
                "/api/v1/cricket/series?limit=20"
        );
        for (int i = 0; i < 120; i++) {
            String path = endpoints.get(i % endpoints.size());
            tasks.add(() -> {
                long t0 = System.nanoTime();
                mockMvc.perform(get(path)).andExpect(status().isOk());
                return System.nanoTime() - t0;
            });
        }
        List<Future<Long>> futures = pool.invokeAll(tasks, 15, TimeUnit.SECONDS);
        long[] concurrentNanos = new long[futures.size()];
        for (int i = 0; i < futures.size(); i++) {
            concurrentNanos[i] = futures.get(i).get();
        }
        pool.shutdownNow();
        Arrays.sort(concurrentNanos);

        // 4. Two-instance coherence: two independent CricketMatchReadService instances sharing the same PG DB
        CricketCacheService instanceACache = new CricketCacheService(256);
        CricketCacheService instanceBCache = new CricketCacheService(256);
        CricketMatchReadService instanceA = new CricketMatchReadService(
                matchRepository, liveStateRepository, instanceACache, null, healthService, objectMapper);
        CricketMatchReadService instanceB = new CricketMatchReadService(
                matchRepository, liveStateRepository, instanceBCache, null, healthService, objectMapper);
        var resA = instanceA.getMatches(CricketMatchStatus.SCHEDULED, 10, CricketMatchFilter.EMPTY);
        var resB = instanceB.getMatches(CricketMatchStatus.SCHEDULED, 10, CricketMatchFilter.EMPTY);
        assertThat(resA.data()).hasSameSizeAs(resB.data());
        assertThat(resA.data().get(0).id()).isEqualTo(resB.data().get(0).id());

        int bbAfter = usageCount(today, "BIGBALLS");
        int hlAfter = usageCount(today, "HIGHLIGHTLY");

        System.out.println("=== PHASE4 BENCHMARK REPORT ===");
        System.out.println("LEGACY_FIND_ALL_P50_MS=" + ms(percentile(legacyLoadMs, 50))
                + " P95_MS=" + ms(percentile(legacyLoadMs, 95)));
        System.out.println("SQL_FILTERED_PAGE_P50_MS=" + ms(percentile(sqlListMs, 50))
                + " P95_MS=" + ms(percentile(sqlListMs, 95)));
        System.out.println("SQL_COMPETITIONS_P50_MS=" + ms(percentile(sqlCompMs, 50))
                + " P95_MS=" + ms(percentile(sqlCompMs, 95)));
        System.out.println("EXPLAIN_INDIA_SCHEDULED=" + String.join(" | ", explainFiltered));
        System.out.println("COLD_HTTP_MS matches=" + coldMatchListMs
                + " detail=" + coldDetailMs
                + " scorecard=" + coldScorecardMs
                + " competitions=" + coldCompetitionsMs);
        System.out.println("WARM_MATCHES_P50_MS=" + ms(percentile(warmMatchList, 50))
                + " P95_MS=" + ms(percentile(warmMatchList, 95)));
        System.out.println("WARM_LIVE_P50_MS=" + ms(percentile(warmLive, 50))
                + " P95_MS=" + ms(percentile(warmLive, 95)));
        System.out.println("WARM_DETAIL_P50_MS=" + ms(percentile(warmDetail, 50))
                + " P95_MS=" + ms(percentile(warmDetail, 95)));
        System.out.println("WARM_SCORECARD_P50_MS=" + ms(percentile(warmScorecard, 50))
                + " P95_MS=" + ms(percentile(warmScorecard, 95)));
        System.out.println("WARM_COMPETITIONS_P50_MS=" + ms(percentile(warmCompetitions, 50))
                + " P95_MS=" + ms(percentile(warmCompetitions, 95)));
        System.out.println("WARM_SERIES_P50_MS=" + ms(percentile(warmSeries, 50))
                + " P95_MS=" + ms(percentile(warmSeries, 95)));
        System.out.println("WARM_STANDINGS_P50_MS=" + ms(percentile(warmStandings, 50))
                + " P95_MS=" + ms(percentile(warmStandings, 95)));
        System.out.println("WARM_HIGHLIGHTS_P50_MS=" + ms(percentile(warmHighlights, 50))
                + " P95_MS=" + ms(percentile(warmHighlights, 95)));
        System.out.println("CONCURRENT_120_P50_MS=" + ms(percentile(concurrentNanos, 50))
                + " P95_MS=" + ms(percentile(concurrentNanos, 95))
                + " MAX_MS=" + ms(concurrentNanos[concurrentNanos.length - 1]));
        System.out.println("CACHE_STATS=" + cacheStatsAfterWarm);
        System.out.println("QUOTA_DELTA_ON_HTTP_READS BIGBALLS=" + (bbAfter - bbBefore)
                + " HIGHLIGHTLY=" + (hlAfter - hlBefore));
        System.out.println("=== END PHASE4 BENCHMARK REPORT ===");

        assertThat(percentile(sqlListMs, 95)).isLessThan(100_000_000L);
        assertThat(percentile(warmMatchList, 95)).isLessThan(300_000_000L);
        assertThat(percentile(warmDetail, 95)).isLessThan(300_000_000L);
        assertThat(percentile(warmScorecard, 95)).isLessThan(300_000_000L);
        assertThat(percentile(concurrentNanos, 95)).isLessThan(300_000_000L);
    }

    private long timeHttp(String path) throws Exception {
        long t0 = System.nanoTime();
        mockMvc.perform(get(path)).andExpect(status().isOk());
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
    }

    private long[] measureHttpNanos(int count, String path) throws Exception {
        long[] durations = new long[count];
        for (int i = 0; i < count; i++) {
            long t0 = System.nanoTime();
            mockMvc.perform(get(path)).andExpect(status().isOk());
            durations[i] = System.nanoTime() - t0;
        }
        Arrays.sort(durations);
        return durations;
    }

    private long[] measureNanos(int count, Callable<Void> action) throws Exception {
        long[] durations = new long[count];
        for (int i = 0; i < count; i++) {
            long t0 = System.nanoTime();
            action.call();
            durations[i] = System.nanoTime() - t0;
        }
        Arrays.sort(durations);
        return durations;
    }

    private static long percentile(long[] sortedNanos, int p) {
        int index = Math.min(sortedNanos.length - 1, Math.max(0, (int) Math.ceil((p / 100.0) * sortedNanos.length) - 1));
        return sortedNanos[index];
    }

    private static String ms(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.2f", nanos / 1_000_000.0);
    }

    private int usageCount(LocalDate day, String provider) {
        return usageRepository.findByDay(day).stream()
                .filter(row -> provider.equals(row.provider()))
                .mapToInt(CricketUsageRepository.UsageRow::requestCount)
                .findFirst()
                .orElse(0);
    }

    private <T> T slowFail() throws InterruptedException {
        Thread.sleep(2_500L);
        throw new RuntimeException("Simulated slow provider outage");
    }
}
