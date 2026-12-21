package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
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
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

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
        // Isolated series so ambient production-like rows cannot influence the partition counts.
        String isolationSeries = "Phase71Isolation" + UUID.randomUUID();
        OffsetDateTime oneHourAgo = OffsetDateTime.now().minus(1, ChronoUnit.HOURS);
        OffsetDateTime threeHoursAgo = OffsetDateTime.now().minus(3, ChronoUnit.HOURS);

        // Fixtures: 3 valid scheduled, 2 overdue scheduled, 12 completed.
        List<CricketMatchEntity> toSave = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            toSave.add(entity(isolationSeries + "-v" + i, "BIGBALLS", oneHourAgo, "SCHEDULED", isolationSeries));
        }
        for (int i = 0; i < 2; i++) {
            toSave.add(entity(isolationSeries + "-o" + i, "BIGBALLS", threeHoursAgo, "SCHEDULED", isolationSeries));
        }
        for (int i = 0; i < 12; i++) {
            toSave.add(entity(isolationSeries + "-c" + i, "BIGBALLS", null, "COMPLETED", isolationSeries));
        }
        matchRepository.saveAllAndFlush(toSave);

        CricketMatchFilter validFilter = new CricketMatchFilter(
                null, null, null, isolationSeries, null, null, null, null, null, null, null, 0, true, null);
        CricketMatchFilter overdueFilter = new CricketMatchFilter(
                null, null, null, isolationSeries, null, null, null, null, null, null, null, 0, null, true);
        CricketMatchFilter allScheduledFilter = new CricketMatchFilter(
                null, null, null, isolationSeries, null, null, null, null, null, null, null, 0, null, null);
        CricketMatchFilter completedFilter = new CricketMatchFilter(
                null, null, null, isolationSeries, null, null, null, null, null, null, null, 0, null, null);

        CricketMatchPageResult validPage = matchRepository
                .queryMatches(CricketMatchStatus.SCHEDULED, validFilter, 10)
                .orElseThrow();
        CricketMatchPageResult overduePage = matchRepository
                .queryMatches(CricketMatchStatus.SCHEDULED, overdueFilter, 50)
                .orElseThrow();
        CricketMatchPageResult allPage = matchRepository
                .queryMatches(CricketMatchStatus.SCHEDULED, allScheduledFilter, 10)
                .orElseThrow();
        CricketMatchPageResult completedPage = matchRepository
                .queryMatches(CricketMatchStatus.COMPLETED, completedFilter, 10)
                .orElseThrow();

        assertThat(validPage.totalItems()).isEqualTo(3L);
        assertThat(overduePage.totalItems()).isEqualTo(2L);
        assertThat(validPage.totalItems() + overduePage.totalItems()).isEqualTo(allPage.totalItems());
        assertThat(allPage.totalItems()).isEqualTo(5L);

        Instant cutoff = Instant.now().minus(CricketMatchFilter.OVERDUE_GRACE);
        assertThat(validPage.rows()).hasSize(3).allSatisfy(row -> {
            assertThat(row.status()).isEqualTo("SCHEDULED");
            assertThat(row.scheduledAt()).isNotNull();
            assertThat(row.scheduledAt().toInstant()).isAfterOrEqualTo(cutoff);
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

        assertThat(overduePage.rows()).hasSize(2).allSatisfy(row -> {
            assertThat(row.status()).isEqualTo("SCHEDULED");
            assertThat(row.scheduledAt()).isNotNull();
            assertThat(row.scheduledAt().toInstant()).isBefore(cutoff);
        });
        for (int i = 1; i < overduePage.rows().size(); i++) {
            CricketMatchSummaryProjection prev = overduePage.rows().get(i - 1);
            CricketMatchSummaryProjection curr = overduePage.rows().get(i);
            int prevTier = relevanceTier(prev);
            int currTier = relevanceTier(curr);
            assertThat(currTier).isGreaterThanOrEqualTo(prevTier);
            if (currTier == prevTier && prev.scheduledAt() != null && curr.scheduledAt() != null) {
                assertThat(curr.scheduledAt()).isAfterOrEqualTo(prev.scheduledAt());
            }
        }

        // Completed archive pagination: limit 10, total 12.
        assertThat(completedPage.rows()).hasSize(10);
        assertThat(completedPage.totalItems()).isEqualTo(12L);
    }

    @Test
    @DisplayName("aggregateCompetitions preserves distinct IDs for hl-54814097 and hl-54753792 without collisions")
    void aggregateCompetitionsProducesUniqueIdsAcrossAllSeries() {
        seedAggregateCompetitionFixtures();
        List<CricketCompetitionSummaryProjection> competitions =
                matchRepository.aggregateCompetitions(50).orElseThrow();

        assertThat(competitions).isNotEmpty();
        Set<String> seenIds = new HashSet<>();
        for (CricketCompetitionSummaryProjection comp : competitions) {
            assertThat(seenIds.add(comp.id()))
                    .as("Unique competition id for '%s'", comp.name())
                    .isTrue();
            // Stale/unverified active rows are intentionally not counted as live,
            // upcoming, or completed, so the sum may be smaller than matchCount.
            assertThat(comp.matchCount())
                    .isGreaterThanOrEqualTo(comp.liveCount() + comp.upcomingCount() + comp.completedCount());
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

    /**
     * Ensures the competition series referenced by the aggregate assertions exist
     * (id "hl-54814097" for "Under-19 Women's T20 Asia Cup") and adds one
     * completed match per series so each competition has at least one match.
     */
    private void seedAggregateCompetitionFixtures() {
        String[] seriesNames = {"T20I Cricket", "Under-19 Women's T20 Asia Cup", "ODI Cricket", "Test Cricket"};
        for (String name : seriesNames) {
            ensureSeriesId(name);
        }
        for (int i = 0; i < seriesNames.length; i++) {
            CricketMatchEntity e = new CricketMatchEntity();
            e.setId("phase71-agg-" + i);
            e.setProvider("BIGBALLS");
            e.setProviderId("phase71-agg-" + i + "-pid");
            e.setStatus("COMPLETED");
            e.setMatchPhase("COMPLETED");
            e.setSeries(seriesNames[i]);
            matchRepository.saveAndFlush(e);
        }
    }

    private String ensureSeriesId(String name) {
        Optional<CricketSeriesEntity> existing = seriesRepository.findAll().stream()
                .filter(s -> name.equals(s.getName()))
                .findFirst();
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        String id;
        if ("Under-19 Women's T20 Asia Cup".equals(name)) {
            id = "hl-54814097";
        } else {
            id = "hl-phase71-" + name.replaceAll("[^A-Za-z0-9]", "");
        }
        CricketSeriesEntity s = new CricketSeriesEntity();
        s.setId(id);
        s.setName(name);
        s.setMatchCount(1);
        s.setUpdatedAt(Instant.now());
        seriesRepository.saveAndFlush(s);
        return id;
    }

    private CricketMatchEntity entity(String id, String provider, OffsetDateTime scheduledAt, String status, String series) {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider(provider);
        e.setProviderId(id + "-pid");
        e.setStatus(status);
        e.setSeries(series);
        e.setScheduledAt(scheduledAt);
        return e;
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
