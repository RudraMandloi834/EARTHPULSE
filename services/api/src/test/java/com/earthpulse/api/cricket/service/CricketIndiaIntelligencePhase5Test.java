package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketMatchSummaryProjection;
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
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketIndiaIntelligencePhase5Test {

    @Autowired private CricketTeamIdentityService identityService;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("India hierarchy separation rejects 'ind' substring false positives like Indonesia, West Indies and Windies")
    void indiaTeamHierarchyAndFalsePositiveRejection() {
        var indMen = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India", "IND", null), "ICC T20I");
        var indWomen = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India Women", "IND-W", null), "Women T20I");
        var indU19 = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India Under-19s", "IND19", null), "U19 World Cup");
        var indWomenU19 = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India Women U19", "INDW19", null), "U19 Women");
        var indA = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India A", "IND-A", null), "India A Tour");
        var indAWomen = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India A Women", "INDW-A", null), "Women A Tour");
        var domestic = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Mumbai", "MUM", null), "Ranji Trophy");
        var franchise = identityService.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Mumbai Indians", "MI", null), "IPL");

        assertThat(indMen.indiaTeam()).isTrue();
        assertThat(indWomen.indiaTeam()).isTrue();
        assertThat(indU19.indiaTeam()).isTrue();
        assertThat(indWomenU19.indiaTeam()).isTrue();
        assertThat(indA.indiaTeam()).isTrue();
        assertThat(indAWomen.indiaTeam()).isTrue();
        assertThat(domestic.indiaTeam()).isTrue();
        assertThat(franchise.indiaTeam()).isTrue();

        assertThat(List.of(
                indMen.teamId(), indWomen.teamId(), indU19.teamId(),
                indWomenU19.teamId(), indA.teamId(), indAWomen.teamId(),
                domestic.teamId(), franchise.teamId()))
                .doesNotHaveDuplicates();

        for (String nonIndia : List.of("Indonesia", "West Indies", "Windies", "Indiana XI")) {
            var resolved = identityService.resolveTeam(CricketProvider.BIGBALLS,
                    new TeamDto(null, nonIndia, null, null), "Global T20");
            assertThat(resolved.indiaTeam()).as("Team %s must never classify as India", nonIndia).isFalse();
        }
    }

    @Test
    @DisplayName("Public /matches endpoint supports verified India sub-categories, IST date boundaries, formats, terminal states, and pagination without false positives")
    void serverSideIndiaSubCategoriesIstBoundariesAndMetadataWorkEndToEnd() throws Exception {
        // Persist controlled 2098 test fixtures covering every India sub-category, false-positives, and terminal statuses
        CricketMatchEntity indMenT20i = buildMatch("p5-ind-men", "SCHEDULED", null, "T20I",
                "India vs Australia T20I", "India vs Australia", "MENS", "INTERNATIONAL", true,
                "MENS_INTERNATIONAL", "2098-03-10T14:00:00Z"); // 19:30 IST on 2098-03-10
        CricketMatchEntity indWomenIstMidnight = buildMatch("p5-ind-women", "SCHEDULED", null, "ODI",
                "India Women Tour", "India Women vs England Women", "WOMENS", "INTERNATIONAL", true,
                "WOMENS_INTERNATIONAL", "2098-03-10T20:00:00Z"); // 01:30 IST on 2098-03-11!
        CricketMatchEntity indU19Abandoned = buildMatch("p5-ind-u19", "ABANDONED", "COMPLETED", "ODI",
                "U19 Series", "India U19 vs Pakistan U19", "YOUTH", "INTERNATIONAL", true,
                "YOUTH_U19", "2098-03-11T04:00:00Z");
        CricketMatchEntity indAPostponed = buildMatch("p5-ind-a", "POSTPONED", "COMPLETED", "FIRST_CLASS",
                "India A Tour", "India A vs Australia A", "MENS", "INTERNATIONAL", true,
                "INDIA_A", "2098-03-11T05:00:00Z");
        CricketMatchEntity domT20 = buildMatch("p5-ind-dom", "COMPLETED", "COMPLETED", "DOMESTIC_T20",
                "Syed Mushtaq Ali Trophy", "Mumbai vs Bengal", "MENS", "DOMESTIC", true,
                "DOMESTIC_INDIA", "2098-03-11T11:00:00Z");
        CricketMatchEntity iplFranchise = buildMatch("p5-ind-ipl", "SCHEDULED", null, "T20",
                "IPL 2098", "Mumbai Indians vs CSK", "MENS", "FRANCHISE", true,
                "FRANCHISE_INDIA", "2098-03-12T14:00:00Z");
        CricketMatchEntity falsePositive = buildMatch("p5-false-pos", "SCHEDULED", null, "T20I",
                "Pacific T20", "Indonesia vs West Indies", "MENS", "INTERNATIONAL", false,
                null, "2098-03-11T08:00:00Z");

        matchRepository.saveAllAndFlush(List.of(
                indMenT20i, indWomenIstMidnight, indU19Abandoned, indAPostponed, domT20, iplFranchise, falsePositive));

        // 1. India-only on 2098-03-11 IST includes indWomenIstMidnight (20:00Z Mar 10 -> 01:30 IST Mar 11) and excludes Indonesia/West Indies!
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("indiaOnly", "true")
                        .param("from", "2098-03-11")
                        .param("to", "2098-03-11")
                        .param("tz", "Asia/Kolkata")
                        .param("limit", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filters.timezone", is("Asia/Kolkata")))
                .andExpect(jsonPath("$.filters.indiaOnly", is(true)))
                .andExpect(jsonPath("$.data[*].id", hasItem("p5-ind-women")))
                .andExpect(jsonPath("$.data[*].id", hasItem("p5-ind-u19")))
                .andExpect(jsonPath("$.data[*].id", not(hasItem("p5-ind-men"))))
                .andExpect(jsonPath("$.data[*].id", not(hasItem("p5-false-pos"))));

        // 2. India Women's sub-category excludes Men's, U19, Domestic, and Franchise
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("indiaCategory", "WOMENS_INTERNATIONAL")
                        .param("from", "2098-03-10")
                        .param("to", "2098-03-12")
                        .param("limit", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filters.indiaCategory", is("WOMENS_INTERNATIONAL")))
                .andExpect(jsonPath("$.data.length()", is(1)))
                .andExpect(jsonPath("$.data[0].id", is("p5-ind-women")))
                .andExpect(jsonPath("$.data[0].indiaMatch", is(true)))
                .andExpect(jsonPath("$.data[0].indiaCategory", is("WOMENS_INTERNATIONAL")));

        // 3. Verified format + status combinations (DOMESTIC_T20 COMPLETED, T20I SCHEDULED, ABANDONED, POSTPONED)
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("indiaCategory", "DOMESTIC_INDIA")
                        .param("format", "DOMESTIC_T20")
                        .param("status", "COMPLETED")
                        .param("from", "2098-03-10")
                        .param("to", "2098-03-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", is(1)))
                .andExpect(jsonPath("$.data[0].id", is("p5-ind-dom")));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "ABANDONED")
                        .param("indiaCategory", "YOUTH_U19")
                        .param("from", "2098-03-10")
                        .param("to", "2098-03-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", is(1)))
                .andExpect(jsonPath("$.data[0].id", is("p5-ind-u19")));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "POSTPONED")
                        .param("indiaCategory", "INDIA_A")
                        .param("from", "2098-03-10")
                        .param("to", "2098-03-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", is(1)))
                .andExpect(jsonPath("$.data[0].id", is("p5-ind-a")));

        // 4. Repository pagination across India matches
        var page0 = matchRepository.queryMatches(null, new CricketMatchFilter(
                null, LocalDate.parse("2098-03-10"), LocalDate.parse("2098-03-12"),
                null, null, null, null, true, null, null, "Asia/Kolkata", 0), 4).orElseThrow();
        var page1 = matchRepository.queryMatches(null, new CricketMatchFilter(
                null, LocalDate.parse("2098-03-10"), LocalDate.parse("2098-03-12"),
                null, null, null, null, true, null, null, "Asia/Kolkata", 1), 4).orElseThrow();
        assertThat(page0.totalItems()).isEqualTo(6);
        assertThat(page0.rows()).extracting(CricketMatchSummaryProjection::id).doesNotContain("p5-false-pos");
        assertThat(page1.rows()).hasSize(2);
    }

    private CricketMatchEntity buildMatch(String id, String status, String phase, String format,
                                          String series, String headline, String category, String scope,
                                          boolean indiaMatch, String indiaCategory, String isoUtc) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider("BIGBALLS");
        e.setProviderId("bb-" + id);
        e.setPrimaryProvider("BIGBALLS");
        e.setStatus(status);
        e.setMatchPhase(phase);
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
        e.setScheduledAt(OffsetDateTime.parse(isoUtc));
        e.setUpdatedAt(Instant.now());
        return e;
    }
}
