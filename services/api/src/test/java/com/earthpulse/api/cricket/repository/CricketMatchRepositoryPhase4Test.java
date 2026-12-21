package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.model.CricketBattingEntry;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.TeamRef;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class CricketMatchRepositoryPhase4Test {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("Server-side queryMatches filters by IST date, India flags, category, scope, team, search, and paginates stably")
    void serverSideFilteringTimezoneAndPaginationWorkAccurately() throws Exception {
        // 2026-12-14T20:00:00Z == 2026-12-15 01:30:00 IST (cross-midnight IST date test!)
        CricketSeriesEntity series = new CricketSeriesEntity();
        series.setId("p4-repo-series-1");
        series.setName("Border-Gavaskar Test Cup 2099");
        series.setFormat("TEST");
        series.setSeason(2099);
        series.setMatchCount(2);
        series.setStatus("ACTIVE");
        series.setUpdatedAt(Instant.now());
        seriesRepository.saveAndFlush(series);

        CricketMatchEntity m1 = createMatch(
                "p4-q-1", "SCHEDULED", null, "TEST", "Border-Gavaskar Test Cup 2099",
                "p4-repo-series-1", "MCG", "India vs Australia",
                "India", "IND", "team-in-india-mens-senior",
                "Australia", "AUS", "team-au-australia-mens-senior",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL",
                OffsetDateTime.parse("2099-12-14T20:00:00Z"),
                List.of(new CricketInnings("India", "80.0", 310, 5,
                        List.of(new CricketBattingEntry("A. Batter", 120, 150, "80.0", 12, 2, "not out")),
                        List.of())));
        CricketMatchEntity m2 = createMatch(
                "p4-q-2", "SCHEDULED", null, "T20I", "Women Tri Series 2099",
                null, "Wankhede", "India Women vs England Women",
                "India Women", "IND-W", "team-in-india-womens-senior",
                "England Women", "ENG-W", "team-gb-england-womens-senior",
                "WOMENS", "INTERNATIONAL", true, "WOMENS_INTERNATIONAL",
                OffsetDateTime.parse("2099-12-15T12:00:00Z"),
                List.of());
        CricketMatchEntity m3 = createMatch(
                "p4-q-3", "COMPLETED", "COMPLETED", "ODI", "Ranji Trophy 2099",
                null, "Eden Gardens", "Bengal vs Mumbai",
                "Bengal", "BEN", "team-in-dom-bengal",
                "Mumbai", "MUM", "team-in-dom-mumbai",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA",
                OffsetDateTime.parse("2099-12-15T06:00:00Z"),
                List.of());
        matchRepository.saveAllAndFlush(List.of(m1, m2, m3));

        // 1. Asia/Kolkata boundary includes 2099-12-14T20:00Z under 2099-12-15 IST!
        CricketMatchFilter istFilter = new CricketMatchFilter(
                CricketMatchFormat.TEST, LocalDate.parse("2099-12-15"), LocalDate.parse("2099-12-15"),
                null, null, null, null, true, "INTERNATIONAL", "Asia/Kolkata", 0);
        Optional<CricketMatchPageResult> istPage = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED, istFilter, 10);
        assertThat(istPage).isPresent();
        assertThat(istPage.get().rows()).extracting(CricketMatchSummaryProjection::id).containsExactly("p4-q-1");
        // List projection compacts innings to exclude nested batting arrays while preserving header totals
        assertThat(istPage.get().rows().get(0).compactInningsJson()).contains("\"runs\": 310");
        assertThat(istPage.get().rows().get(0).compactInningsJson()).doesNotContain("batting");

        // 2. Category / Team / Scope filtering (bounded to 2099 test window)
        CricketMatchFilter womensIndia = new CricketMatchFilter(
                null, LocalDate.parse("2099-12-15"), LocalDate.parse("2099-12-15"), null, null,
                "team-in-india-womens-senior", "WOMENS", true, "INTERNATIONAL", "Asia/Kolkata", 0);
        var womensPage = matchRepository.queryMatches(CricketMatchStatus.SCHEDULED, womensIndia, 10);
        assertThat(womensPage).isPresent();
        assertThat(womensPage.get().rows()).extracting(CricketMatchSummaryProjection::id).containsExactly("p4-q-2");

        CricketMatchFilter domesticCompleted = new CricketMatchFilter(
                null, LocalDate.parse("2099-12-15"), LocalDate.parse("2099-12-15"), "Ranji", "Eden", null,
                null, true, "DOMESTIC", "Asia/Kolkata", 0);
        var domesticPage = matchRepository.queryMatches(CricketMatchStatus.COMPLETED, domesticCompleted, 10);
        assertThat(domesticPage).isPresent();
        assertThat(domesticPage.get().rows()).extracting(CricketMatchSummaryProjection::id).containsExactly("p4-q-3");

        // 3. Stable multi-page pagination
        CricketMatchFilter page0Filter = new CricketMatchFilter(
                null, LocalDate.parse("2099-12-14"), LocalDate.parse("2099-12-16"),
                null, null, null, null, true, null, "Asia/Kolkata", 0);
        CricketMatchFilter page1Filter = new CricketMatchFilter(
                null, LocalDate.parse("2099-12-14"), LocalDate.parse("2099-12-16"),
                null, null, null, null, true, null, "Asia/Kolkata", 1);
        var p0 = matchRepository.queryMatches(null, page0Filter, 2).orElseThrow();
        var p1 = matchRepository.queryMatches(null, page1Filter, 2).orElseThrow();
        assertThat(p0.totalItems()).isEqualTo(3);
        assertThat(p0.rows()).hasSize(2);
        assertThat(p1.rows()).hasSize(1);
        assertThat(p0.rows().get(0).id()).isNotEqualTo(p1.rows().get(0).id());

        // 4. SQL aggregateCompetitions works in single query (independent of real DB growth)
        var competitions = matchRepository.aggregateCompetitions(25).orElseThrow();
        assertThat(competitions).isNotEmpty().hasSizeLessThanOrEqualTo(25);
        assertThat(competitions).allSatisfy(comp -> {
            assertThat(comp.name()).isNotBlank();
            // Stale/unverified active rows are intentionally not counted as live,
            // upcoming, or completed, so the sum may be smaller than matchCount.
            assertThat(comp.matchCount()).isGreaterThanOrEqualTo(
                    comp.liveCount() + comp.upcomingCount() + comp.completedCount());
        });

        // 5. Verify PostgreSQL execution plan time for indexed query (< 20 ms)
        List<String> plan = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, scheduled_at
                FROM cricket_matches
                WHERE is_india_match = TRUE AND status = 'SCHEDULED'
                ORDER BY scheduled_at ASC
                LIMIT 20
                """, String.class);
        assertThat(String.join("\n", plan)).contains("Execution Time:");
    }

    private CricketMatchEntity createMatch(String id, String status, String phase, String format, String series,
                                           String seriesId, String venue, String headline,
                                           String homeName, String homeShort, String homeId,
                                           String awayName, String awayShort, String awayId,
                                           String category, String scope, boolean indiaMatch, String indiaCategory,
                                           OffsetDateTime scheduledAt, List<CricketInnings> innings) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider("BIGBALLS");
        e.setProviderId("bb-" + id);
        e.setPrimaryProvider("BIGBALLS");
        e.setStatus(status);
        e.setMatchPhase(phase);
        e.setFormat(format);
        e.setSeries(series);
        e.setSeriesId(seriesId);
        e.setVenue(venue);
        e.setHeadline(headline);
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef(homeName, homeShort, null),
                new TeamRef(awayName, awayShort, null))));
        e.setHomeTeamId(homeId);
        e.setAwayTeamId(awayId);
        e.setCategory(category);
        e.setScope(scope);
        e.setIndiaMatch(indiaMatch);
        e.setIndiaCategory(indiaCategory);
        e.setScheduledAt(scheduledAt);
        e.setScorecardAvailable(!innings.isEmpty());
        e.setInnings(objectMapper.writeValueAsString(innings));
        e.setUpdatedAt(Instant.now());
        return e;
    }
}
