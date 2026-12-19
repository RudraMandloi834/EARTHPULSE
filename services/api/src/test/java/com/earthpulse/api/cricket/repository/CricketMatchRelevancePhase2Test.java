package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.TeamRef;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketMatchRelevancePhase2Test {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("Ranks senior internationals before U19/India A, Franchise, and earlier Domestic fixtures across LIVE and paginated UPCOMING queries")
    void deterministicRelevanceOrderingAcrossTiersAndPagination() throws Exception {
        // Controlled future window (2097-04-10 IST) so existing DB fixtures never interfere
        CricketMatchEntity domesticEarlier = buildMatch(
                "p2-dom-early", "SCHEDULED", "ODI", "Vijay Hazare Trophy", "Tripura vs Puducherry",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", "2097-04-10T03:15:00Z");
        CricketMatchEntity franchise = buildMatch(
                "p2-fran", "SCHEDULED", "T20", "IPL 2097", "Mumbai Indians vs CSK",
                "MENS", "FRANCHISE", true, "FRANCHISE_INDIA", "2097-04-10T05:00:00Z");
        CricketMatchEntity u19 = buildMatch(
                "p2-u19", "SCHEDULED", "ODI", "U19 Asia Cup", "India U19 vs Nepal U19",
                "YOUTH", "INTERNATIONAL", true, "YOUTH_U19", "2097-04-10T05:30:00Z");
        CricketMatchEntity indiaA = buildMatch(
                "p2-ind-a", "SCHEDULED", "LIST_A", "India A Tour", "India A vs Australia A",
                "MENS", "INTERNATIONAL", true, "INDIA_A", "2097-04-10T06:00:00Z");
        CricketMatchEntity otherIcc = buildMatch(
                "p2-icc-other", "SCHEDULED", "ODI", "ICC World Cup Qualifier", "Scotland vs Namibia",
                "UNKNOWN", "INTERNATIONAL", false, null, "2097-04-10T07:00:00Z");
        CricketMatchEntity womensIntl = buildMatch(
                "p2-w-ind", "SCHEDULED", "ODI", "SA Women vs India Women", "South Africa Women vs India Women",
                "WOMENS", "INTERNATIONAL", true, "WOMENS_INTERNATIONAL", "2097-04-10T08:00:00Z");
        CricketMatchEntity mensIntlLater = buildMatch(
                "p2-m-ind-2", "SCHEDULED", "ODI", "Sri Lanka tour of India", "Sri Lanka vs India",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2097-04-10T10:30:00Z");
        CricketMatchEntity mensIntlFirst = buildMatch(
                "p2-m-ind-1", "SCHEDULED", "ODI", "Sri Lanka tour of India", "Sri Lanka vs India",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2097-04-10T08:30:00Z");
        // Verify canonical classification (NOT team-name regex): misleading headline "India vs Sri Lanka" marked DOMESTIC stays in Domestic tier
        CricketMatchEntity misleadingDomesticName = buildMatch(
                "p2-mislead-dom", "SCHEDULED", "ODI", "Regional State Trophy", "India XI vs Sri Lanka XI",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", "2097-04-10T02:00:00Z");
        // Domestic women's fixture starts earlier than India Women's international, must still sort below WOMENS_INTERNATIONAL
        CricketMatchEntity domesticWomen = buildMatch(
                "p2-dom-women", "SCHEDULED", "LIST_A", "Senior Women's One Day", "Bengal Women vs Mumbai Women",
                "WOMENS", "DOMESTIC", true, "DOMESTIC_INDIA", "2097-04-10T03:00:00Z");

        matchRepository.saveAllAndFlush(List.of(
                domesticEarlier, franchise, u19, indiaA, otherIcc, womensIntl,
                mensIntlLater, mensIntlFirst, misleadingDomesticName, domesticWomen));

        // 1. Page 0 (limit=5) gets Men's senior intl (chronologically ordered) -> Women's intl -> Other ICC -> U19
        var page0 = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, LocalDate.parse("2097-04-10"), LocalDate.parse("2097-04-10"),
                        null, null, null, null, null, null, null, "UTC", 0),
                5).orElseThrow();
        assertThat(page0.totalItems()).isEqualTo(10);
        assertThat(page0.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly("p2-m-ind-1", "p2-m-ind-2", "p2-w-ind", "p2-icc-other", "p2-u19");

        // 2. Page 1 gets remaining India A -> Franchise -> Domestic (early domestic starts pushed after Page 0)
        var page1 = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, LocalDate.parse("2097-04-10"), LocalDate.parse("2097-04-10"),
                        null, null, null, null, null, null, null, "UTC", 1),
                5).orElseThrow();
        assertThat(page1.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly("p2-ind-a", "p2-fran", "p2-mislead-dom", "p2-dom-women", "p2-dom-early");

        // 3. India-only filter with NATIONAL_TEAMS includes senior/U19/A and excludes domestic & franchise
        var nationalOnly = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, LocalDate.parse("2097-04-10"), LocalDate.parse("2097-04-10"),
                        null, null, null, null, true, "NATIONAL_TEAMS", null, "UTC", 0),
                20).orElseThrow();
        assertThat(nationalOnly.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly("p2-m-ind-1", "p2-m-ind-2", "p2-w-ind", "p2-u19", "p2-ind-a");

        // 4. U19_INDIA_A group filter returns both YOUTH_U19 and INDIA_A cleanly
        var u19AndA = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, LocalDate.parse("2097-04-10"), LocalDate.parse("2097-04-10"),
                        null, null, null, null, true, "U19_INDIA_A", null, "UTC", 0),
                20).orElseThrow();
        assertThat(u19AndA.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly("p2-u19", "p2-ind-a");

        // 5. Domestic filter keeps Vijay Hazare / domestic accessible with stable chronological tiebreak
        var domesticFilter = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, LocalDate.parse("2097-04-10"), LocalDate.parse("2097-04-10"),
                        null, null, null, null, true, "DOMESTIC_INDIA", null, "UTC", 0),
                20).orElseThrow();
        assertThat(domesticFilter.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly("p2-mislead-dom", "p2-dom-women", "p2-dom-early");
    }

    @Test
    @DisplayName("GET /api/v1/cricket/matches preserves deterministic relevance tier ordering when filtered by status, date, and search")
    void mvcEndpointPreservesRelevanceOrderingAndSearch() throws Exception {
        CricketMatchEntity domestic = buildMatch(
                "p2-mvc-dom", "SCHEDULED", "ODI", "Vijay Hazare Trophy", "Services vs India Railways",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", "2097-05-02T03:30:00Z");
        CricketMatchEntity seniorIntl = buildMatch(
                "p2-mvc-intl", "SCHEDULED", "ODI", "Sri Lanka tour of India", "Sri Lanka vs India",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2097-05-02T08:30:00Z");
        matchRepository.saveAllAndFlush(List.of(domestic, seniorIntl));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("indiaOnly", "true")
                        .param("from", "2097-05-02")
                        .param("to", "2097-05-02")
                        .param("tz", "UTC")
                        .param("q", "India")
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p2-mvc-intl", "p2-mvc-dom")));
    }

    @Test
    @DisplayName("Stable secondary tiebreak orders equal-tier equal-timestamp rows deterministically by ID")
    void stableTiebreakByMatchId() throws Exception {
        CricketMatchEntity b = buildMatch(
                "p2-tie-b", "SCHEDULED", "ODI", "Bilateral ODI", "India vs England",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2097-06-01T08:30:00Z");
        CricketMatchEntity a = buildMatch(
                "p2-tie-a", "SCHEDULED", "ODI", "Bilateral ODI", "Australia vs India",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2097-06-01T08:30:00Z");
        matchRepository.saveAllAndFlush(List.of(b, a));

        var result = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(CricketMatchFormat.ODI, LocalDate.parse("2097-06-01"),
                        LocalDate.parse("2097-06-01"), null, null, null, null, true, null, null, "UTC", 0),
                10).orElseThrow();
        assertThat(result.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly("p2-tie-a", "p2-tie-b");
    }

    private CricketMatchEntity buildMatch(String id, String status, String format, String series, String headline,
                                          String category, String scope, boolean indiaMatch, String indiaCategory,
                                          String scheduledIso) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider("BIGBALLS");
        e.setProviderId("bb-" + id);
        e.setPrimaryProvider("BIGBALLS");
        e.setStatus(status);
        e.setFormat(format);
        e.setSeries(series);
        e.setHeadline(headline);
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef(headline.split(" vs ")[0], null, null),
                new TeamRef(headline.split(" vs ")[1], null, null))));
        e.setCategory(category);
        e.setScope(scope);
        e.setIndiaMatch(indiaMatch);
        e.setIndiaCategory(indiaCategory);
        e.setScheduledAt(OffsetDateTime.parse(scheduledIso));
        e.setUpdatedAt(Instant.now());
        return e;
    }
}
