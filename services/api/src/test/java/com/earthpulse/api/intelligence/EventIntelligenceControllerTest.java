package com.earthpulse.api.intelligence;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.intelligence.dto.*;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.intelligence.service.EventIntelligenceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class EventIntelligenceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private EventIntelligenceService intelligenceService;

    private ClusterSummaryDto createSummaryDto(String id, String title, EvolutionState state, double score) {
        return new ClusterSummaryDto(
                id,
                title,
                "Summary for " + title,
                "EARTHQUAKE",
                state,
                score,
                ConfidenceLevel.HIGH,
                new ClusterLocationDto("Tokyo, Japan", 35.6762, 139.6503, true),
                Instant.parse("2026-11-01T10:00:00Z"),
                Instant.parse("2026-11-01T12:00:00Z"),
                5,
                1,
                3,
                List.of("reuters.com", "apnews.com", "bbc.com")
        );
    }

    private IntelligenceClusterDto createClusterDto(String id, String title, EvolutionState state, double score) {
        ClusterLocationDto primaryLoc = new ClusterLocationDto("Tokyo, Japan", 35.6762, 139.6503, true);
        ImpactAssessmentDto impact = new ImpactAssessmentDto(
                score,
                "HIGH",
                ConfidenceLevel.HIGH,
                List.of("Hazard Severity: HIGH", "Corroboration: Multi-source (+18 pts)"),
                List.of("Casualty metrics pending agency confirmation"),
                null,
                false,
                null
        );
        ClusterEvidenceDto evidence = new ClusterEvidenceDto(
                "Anchored to USGS telemetry",
                List.of("Tokyo"),
                "EARTHQUAKE",
                45.0,
                2L,
                3
        );
        ClusterTimelineEventDto timelineEvent = new ClusterTimelineEventDto(
                "tl-1",
                Instant.parse("2026-11-01T10:00:00Z"),
                "Initial seismic detection",
                "USGS detected M6.2 tremor",
                "PHYSICAL_DETECTION",
                "USGS",
                "https://earthquake.usgs.gov",
                35.6762,
                139.6503
        );

        return new IntelligenceClusterDto(
                id,
                title,
                "Detailed summary for " + title,
                "EARTHQUAKE",
                state,
                "Incident trajectory is actively escalating with multiple reports",
                impact,
                evidence,
                primaryLoc,
                List.of(primaryLoc),
                Instant.parse("2026-11-01T10:00:00Z"),
                Instant.parse("2026-11-01T12:00:00Z"),
                5,
                1,
                3,
                Collections.emptyList(),
                Collections.emptyList(),
                List.of(timelineEvent)
        );
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/clusters returns HTTP 200 with paginated cluster summaries")
    void shouldReturnPaginatedClusters() throws Exception {
        ClusterSummaryDto summary = createSummaryDto("cluster-1", "M6.2 Tokyo Earthquake", EvolutionState.ESCALATING, 78.5);
        PagedResponse<ClusterSummaryDto> paged = PagedResponse.of(List.of(summary), 0, 20);

        given(intelligenceService.getClusters(any(), any(), any(), any(), anyInt(), anyInt()))
                .willReturn(paged);

        mockMvc.perform(get("/api/v1/intelligence/clusters")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].clusterId", is("cluster-1")))
                .andExpect(jsonPath("$.content[0].evolutionState", is("ESCALATING")))
                .andExpect(jsonPath("$.content[0].impactScore", is(78.5)))
                .andExpect(jsonPath("$.content[0].primaryLocation.name", is("Tokyo, Japan")))
                .andExpect(jsonPath("$.totalElements", is(1)));
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/clusters/{id} returns HTTP 200 with full cluster details")
    void shouldReturnClusterDetails() throws Exception {
        IntelligenceClusterDto cluster = createClusterDto("cluster-101", "M6.2 Tokyo Earthquake", EvolutionState.ESCALATING, 78.5);

        given(intelligenceService.getClusterById("cluster-101"))
                .willReturn(Optional.of(cluster));

        mockMvc.perform(get("/api/v1/intelligence/clusters/cluster-101")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clusterId", is("cluster-101")))
                .andExpect(jsonPath("$.evolutionState", is("ESCALATING")))
                .andExpect(jsonPath("$.impactAssessment.score", is(78.5)))
                .andExpect(jsonPath("$.timeline", hasSize(1)))
                .andExpect(jsonPath("$.evidence.hazardCategory", is("EARTHQUAKE")));
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/clusters/{id} returns HTTP 404 when cluster does not exist")
    void shouldReturn404WhenNotFound() throws Exception {
        given(intelligenceService.getClusterById("nonexistent"))
                .willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/intelligence/clusters/nonexistent")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/clusters/{id}/timeline returns HTTP 200 with chronological events")
    void shouldReturnClusterTimeline() throws Exception {
        ClusterTimelineEventDto timelineEvent = new ClusterTimelineEventDto(
                "tl-1",
                Instant.parse("2026-11-01T10:00:00Z"),
                "Initial seismic detection",
                "USGS detected M6.2 tremor",
                "PHYSICAL_DETECTION",
                "USGS",
                "https://earthquake.usgs.gov",
                35.6762,
                139.6503
        );

        given(intelligenceService.getClusterTimeline("cluster-101"))
                .willReturn(List.of(timelineEvent));

        mockMvc.perform(get("/api/v1/intelligence/clusters/cluster-101/timeline")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is("tl-1")))
                .andExpect(jsonPath("$[0].eventType", is("PHYSICAL_DETECTION")));
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/clusters/{id}/corroboration returns HTTP 200 with corroboration details")
    void shouldReturnClusterCorroboration() throws Exception {
        com.earthpulse.api.intelligence.dto.EventCorroborationDto corr = new com.earthpulse.api.intelligence.dto.EventCorroborationDto(
                "cluster-101",
                4,
                6,
                2,
                com.earthpulse.api.intelligence.model.CorroborationStrength.MODERATE,
                75.0,
                2,
                List.of("US", "JP"),
                List.of(),
                List.of(),
                new com.earthpulse.api.intelligence.dto.SourceDiversityDto(0.8, 2, 2, true, List.of("US", "JP"), List.of(), 100.0),
                "Corroborated across 4 sources"
        );

        given(intelligenceService.getClusterCorroboration("cluster-101")).willReturn(Optional.of(corr));

        mockMvc.perform(get("/api/v1/intelligence/clusters/cluster-101/corroboration")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clusterId", is("cluster-101")))
                .andExpect(jsonPath("$.independentPublisherCount", is(4)))
                .andExpect(jsonPath("$.corroborationStrength", is("MODERATE")));
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/clusters/{id}/conflicts returns HTTP 200 with detected report conflicts")
    void shouldReturnClusterConflicts() throws Exception {
        com.earthpulse.api.intelligence.dto.ReportConflictDto conflict = new com.earthpulse.api.intelligence.dto.ReportConflictDto(
                "conf-1",
                com.earthpulse.api.intelligence.model.ConflictCategory.CASUALTIES,
                com.earthpulse.api.intelligence.model.ConflictStatus.TEMPORAL_UPDATE,
                "Fatalities Update",
                "Later report updates fatality numbers",
                List.of(),
                Instant.now(),
                "Progression over time"
        );

        given(intelligenceService.getClusterConflicts("cluster-101")).willReturn(List.of(conflict));

        mockMvc.perform(get("/api/v1/intelligence/clusters/cluster-101/conflicts")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].category", is("CASUALTIES")))
                .andExpect(jsonPath("$[0].status", is("TEMPORAL_UPDATE")));
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/breaking returns HTTP 200 with breaking news clusters")
    void shouldReturnBreakingNewsFeed() throws Exception {
        ClusterSummaryDto summary = createSummaryDto("cluster-brk", "Breaking Wildfire Surge", EvolutionState.ESCALATING, 85.0);
        PagedResponse<ClusterSummaryDto> paged = PagedResponse.of(List.of(summary), 0, 20);

        given(intelligenceService.getBreakingNews(any(), any(), anyInt(), anyInt())).willReturn(paged);

        mockMvc.perform(get("/api/v1/intelligence/breaking")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].clusterId", is("cluster-brk")));
    }

    @Test
    @DisplayName("GET /api/v1/intelligence/publishers/{id}/reliability returns HTTP 200 with reliability scoring")
    void shouldReturnPublisherReliability() throws Exception {
        com.earthpulse.api.intelligence.dto.PublisherReliabilityDto rel = new com.earthpulse.api.intelligence.dto.PublisherReliabilityDto(
                null,
                "The Hindu",
                "thehindu.com",
                88.0,
                com.earthpulse.api.intelligence.model.ConfidenceLevel.HIGH,
                "1.0.0",
                java.util.Map.of("provenance", 30.0, "sourceHealth", 25.0),
                List.of("Healthy"),
                List.of(),
                Instant.now()
        );

        given(intelligenceService.getPublisherReliability("thehindu.com")).willReturn(Optional.of(rel));

        mockMvc.perform(get("/api/v1/intelligence/publishers/thehindu.com/reliability")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.domain", is("thehindu.com")))
                .andExpect(jsonPath("$.reliabilityScore", is(88.0)))
                .andExpect(jsonPath("$.confidence", is("HIGH")));
    }
}
