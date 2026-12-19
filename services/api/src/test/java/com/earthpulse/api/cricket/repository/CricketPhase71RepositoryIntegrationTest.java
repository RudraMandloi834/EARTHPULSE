package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.model.CricketCompetition;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketMatchRefreshService;
import com.earthpulse.api.cricket.service.CricketProviderHealthService;
import com.earthpulse.api.cricket.service.CricketSeriesReadService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional
class CricketPhase71RepositoryIntegrationTest {

    @Autowired
    private CricketMatchRepository matchRepository;

    @Autowired
    private CricketSeriesRepository seriesRepository;

    @Test
    @DisplayName("excludeOverdue=true removes overdue rows before pagination while preserving scheduledAt ASC order and Results")
    void excludeOverdueAndOverdueOnlyPartitionScheduledCleanly() {
        CricketMatchFilter validFilter = new CricketMatchFilter(
                null, null, null, null, null, null, null, null, null, null, "Asia/Kolkata", 0, true, null);
        CricketMatchFilter overdueFilter = new CricketMatchFilter(
                null, null, null, null, null, null, null, null, null, null, "Asia/Kolkata", 0, null, true);
        CricketMatchFilter allScheduledFilter = new CricketMatchFilter(
                null, null, null, null, null, null, null, null, null, null, "Asia/Kolkata", 0);

        CricketMatchPageResult validPage = matchRepository
                .queryMatches(CricketMatchStatus.SCHEDULED, validFilter, 10)
                .orElseThrow();
        CricketMatchPageResult overduePage = matchRepository
                .queryMatches(CricketMatchStatus.SCHEDULED, overdueFilter, 50)
                .orElseThrow();
        CricketMatchPageResult allPage = matchRepository
                .queryMatches(CricketMatchStatus.SCHEDULED, allScheduledFilter, 10)
                .orElseThrow();

        assertThat(validPage.totalItems() + overduePage.totalItems()).isEqualTo(allPage.totalItems());
        assertThat(validPage.totalItems()).isGreaterThanOrEqualTo(442L);
        assertThat(overduePage.totalItems()).isGreaterThanOrEqualTo(25L);

        Instant cutoff = Instant.now().minus(CricketMatchFilter.OVERDUE_GRACE);
        assertThat(validPage.rows()).isNotEmpty().allSatisfy(row -> {
            assertThat(row.status()).isEqualTo("SCHEDULED");
            if (row.scheduledAt() != null) {
                assertThat(row.scheduledAt().toInstant()).isAfterOrEqualTo(cutoff);
            }
        });
        for (int i = 1; i < validPage.rows().size(); i++) {
            CricketMatchSummaryProjection prev = validPage.rows().get(i - 1);
            CricketMatchSummaryProjection curr = validPage.rows().get(i);
            int prevTier = relevanceTier(prev);
            int currTier = relevanceTier(curr);
            assertThat(currTier).isGreaterThanOrEqualTo(prevTier);
            if (currTier == prevTier && prev.scheduledAt() != null && curr.scheduledAt() != null) {
                assertThat(curr.scheduledAt()).isAfterOrEqualTo(prev.scheduledAt());
            }
        }

        assertThat(overduePage.rows()).isNotEmpty().allSatisfy(row -> {
            assertThat(row.status()).isEqualTo("SCHEDULED");
            assertThat(row.scheduledAt()).isNotNull();
            assertThat(row.scheduledAt().toInstant()).isBefore(cutoff);
        });

        // Completed archive pagination remains unaffected
        CricketMatchPageResult completedPage = matchRepository
                .queryMatches(CricketMatchStatus.COMPLETED, CricketMatchFilter.EMPTY, 10)
                .orElseThrow();
        assertThat(completedPage.rows()).hasSize(10);
        assertThat(completedPage.totalItems()).isGreaterThanOrEqualTo(97L);
    }

    @Test
    @DisplayName("aggregateCompetitions preserves distinct IDs for hl-54814097 and hl-54753792 without collisions")
    void aggregateCompetitionsProducesUniqueIdsAcrossAllSeries() {
        List<CricketCompetitionSummaryProjection> competitions =
                matchRepository.aggregateCompetitions(50).orElseThrow();

        assertThat(competitions).isNotEmpty();
        Set<String> seenIds = new HashSet<>();
        for (CricketCompetitionSummaryProjection comp : competitions) {
            assertThat(seenIds.add(comp.id()))
                    .as("Unique competition id for '%s'", comp.name())
                    .isTrue();
            assertThat(comp.matchCount())
                    .isEqualTo(comp.liveCount() + comp.upcomingCount() + comp.completedCount());
        }

        Optional<CricketCompetitionSummaryProjection> t20iCricket = competitions.stream()
                .filter(c -> "T20I Cricket".equals(c.name())).findFirst();
        Optional<CricketCompetitionSummaryProjection> asiaCup = competitions.stream()
                .filter(c -> "Under-19 Women's T20 Asia Cup".equals(c.name())).findFirst();
        Optional<CricketCompetitionSummaryProjection> odiCricket = competitions.stream()
                .filter(c -> "ODI Cricket".equals(c.name())).findFirst();
        Optional<CricketCompetitionSummaryProjection> testCricket = competitions.stream()
                .filter(c -> "Test Cricket".equals(c.name())).findFirst();

        if (t20iCricket.isPresent() && asiaCup.isPresent()) {
            assertThat(t20iCricket.get().id()).isNotEqualTo(asiaCup.get().id());
            assertThat(asiaCup.get().id()).isEqualTo("hl-54814097");
        }
        if (odiCricket.isPresent() && testCricket.isPresent()) {
            assertThat(odiCricket.get().id()).isNotEqualTo(testCricket.get().id());
        }
    }

    @Test
    @DisplayName("CricketSeriesReadService deduplicates any synthetic competition ID collisions deterministically")
    void seriesReadServiceDeduplicatesAnyIdCollision() {
        CricketMatchRepository mockMatchRepo = mock(CricketMatchRepository.class);
        when(mockMatchRepo.aggregateCompetitions(10)).thenReturn(Optional.of(List.of(
                new CricketCompetitionSummaryProjection("hl-54814097", "T20I Cricket", "T20I", 2026, 10, 1, 5, 4),
                new CricketCompetitionSummaryProjection("hl-54814097", "Under-19 Women's T20 Asia Cup", "T20", 2026, 4, 1, 1, 2)
        )));

        CricketSeriesReadService service = new CricketSeriesReadService(
                seriesRepository,
                mockMatchRepo,
                mock(CricketStandingRepository.class),
                new CricketCacheService(32),
                mock(CricketMatchRefreshService.class),
                mock(CricketProviderHealthService.class),
                new ObjectMapper());

        List<CricketCompetition> result = service.getCompetitions(10).data();
        assertThat(result).hasSize(2);
        assertThat(result.get(0).id()).isEqualTo("hl-54814097");
        assertThat(result.get(1).id()).isNotEqualTo(result.get(0).id()).startsWith("hl-54814097:");
    }

    private static int relevanceTier(CricketMatchSummaryProjection row) {
        String indiaCat = row.indiaCategory() == null ? "" : row.indiaCategory().trim().toUpperCase();
        String scope = row.scope() == null ? "" : row.scope().trim().toUpperCase();
        String cat = row.category() == null ? "" : row.category().trim().toUpperCase();
        boolean nonAdultOrLocal = "YOUTH_U19".equals(indiaCat) || "INDIA_A".equals(indiaCat)
                || "DOMESTIC_INDIA".equals(indiaCat) || "FRANCHISE_INDIA".equals(indiaCat);
        if (row.indiaMatch() && "MENS_INTERNATIONAL".equals(indiaCat)) return 10;
        if ("INTERNATIONAL".equals(scope) && "MENS".equals(cat) && !nonAdultOrLocal) return 15;
        if (row.indiaMatch() && "WOMENS_INTERNATIONAL".equals(indiaCat)) return 20;
        if ("INTERNATIONAL".equals(scope) && "WOMENS".equals(cat) && !nonAdultOrLocal) return 25;
        if ("INTERNATIONAL".equals(scope) && !"YOUTH".equals(cat) && !nonAdultOrLocal) return 30;
        if ("INDIA_A".equals(indiaCat) || "YOUTH_U19".equals(indiaCat)) return 40;
        if ("YOUTH".equals(cat)) return 42;
        if ("FRANCHISE_INDIA".equals(indiaCat)) return 50;
        if ("FRANCHISE".equals(scope)) return 52;
        if ("DOMESTIC_INDIA".equals(indiaCat)) return 60;
        if ("DOMESTIC".equals(scope)) return 62;
        return 70;
    }
}
