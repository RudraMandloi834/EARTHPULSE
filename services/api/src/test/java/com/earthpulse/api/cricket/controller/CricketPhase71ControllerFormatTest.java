package com.earthpulse.api.cricket.controller;

import com.earthpulse.api.cricket.model.CricketAppliedFilters;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.service.CricketMatchReadService;
import com.earthpulse.api.cricket.service.CricketPlayerReadService;
import com.earthpulse.api.cricket.service.CricketScorecardService;
import com.earthpulse.api.cricket.service.CricketSeriesReadService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CricketPhase71ControllerFormatTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CricketMatchReadService matchReadService;

    @MockBean
    private CricketScorecardService scorecardService;

    @MockBean
    private CricketSeriesReadService seriesReadService;

    @MockBean
    private CricketPlayerReadService playerReadService;

    @ParameterizedTest
    @CsvSource({
            "TEST, TEST, Test",
            "Test, TEST, Test",
            "FIRST_CLASS, FIRST_CLASS, First-Class",
            "First-Class, FIRST_CLASS, First-Class",
            "LIST_A, LIST_A, List A",
            "List A, LIST_A, List A",
            "DOMESTIC_T20, DOMESTIC_T20, Domestic T20",
            "Domestic T20, DOMESTIC_T20, Domestic T20",
            "THE_HUNDRED, THE_HUNDRED, The Hundred",
            "The Hundred, THE_HUNDRED, The Hundred",
            "ODI, ODI, ODI",
            "T20I, T20I, T20I",
            "T20, T20, T20",
            "T10, T10, T10",
            "UNKNOWN, UNKNOWN, Unknown",
            "Unknown, UNKNOWN, Unknown"
    })
    @DisplayName("GET /matches binds enum names and display labels for CricketMatchFormat and preserves @JsonValue")
    void bindsAllFormatEnumsAndLabels(String rawParam, CricketMatchFormat expectedEnum, String expectedJsonLabel)
            throws Exception {
        CricketMatch match = new CricketMatch(
                "m-fmt-1",
                "India vs Australia",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null)),
                expectedEnum,
                "Test Series",
                "MCG",
                OffsetDateTime.parse("2026-12-20T05:00:00Z"),
                CricketMatchStatus.SCHEDULED,
                null,
                List.of(),
                false,
                null);
        given(matchReadService.getMatchesForStatuses(any(), anyInt(), any(CricketMatchFilter.class)))
                .willAnswer(invocation -> {
                    CricketMatchFilter filter = invocation.getArgument(2);
                    return new CricketResponse<>(
                            List.of(match),
                            CricketDataStatus.of(false, false, List.of(), Instant.now(),
                                    CricketDataFreshness.FRESH, Instant.now(), List.of("BIGBALLS"), "AVAILABLE"),
                            null,
                            CricketAppliedFilters.from(CricketMatchStatus.SCHEDULED, filter));
                });

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("format", rawParam)
                        .param("limit", "24"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].format", is(expectedJsonLabel)))
                .andExpect(jsonPath("$.filters.format", is(expectedJsonLabel)));

        ArgumentCaptor<CricketMatchFilter> captor = ArgumentCaptor.forClass(CricketMatchFilter.class);
        verify(matchReadService).getMatchesForStatuses(any(), anyInt(), captor.capture());
        assertThat(captor.getValue().format()).isEqualTo(expectedEnum);
    }

    @Test
    @DisplayName("Invalid CricketMatchFormat value returns clean 400 TYPE_MISMATCH without unhandled exception")
    void rejectsInvalidFormatWithCleanTypeMismatch() throws Exception {
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("format", "InvalidSportFormat")
                        .param("limit", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("TYPE_MISMATCH")))
                .andExpect(jsonPath("$.status", is(400)));
    }

    @Test
    @DisplayName("GET /matches passes excludeOverdue and overdueOnly parameters to CricketMatchReadService")
    void forwardsOverdueFilterFlags() throws Exception {
        given(matchReadService.getMatches(any(), anyInt(), any(CricketMatchFilter.class)))
                .willReturn(new CricketResponse<>(
                        List.of(),
                        CricketDataStatus.of(false, false, List.of(), Instant.now(),
                                CricketDataFreshness.FRESH, Instant.now(), List.of(), "EMPTY")));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("excludeOverdue", "true")
                        .param("limit", "24"))
                .andExpect(status().isOk());

        ArgumentCaptor<CricketMatchFilter> captor = ArgumentCaptor.forClass(CricketMatchFilter.class);
        verify(matchReadService).getMatches(any(), anyInt(), captor.capture());
        assertThat(captor.getValue().excludeOverdue()).isTrue();
        assertThat(captor.getValue().overdueOnly()).isNull();
    }
}
