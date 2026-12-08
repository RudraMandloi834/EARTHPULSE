package com.earthpulse.api.ingestion;

import com.earthpulse.api.ingestion.dto.SourceStatusResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(
        properties = "earthpulse.admin.api-key=test-admin-key-12345"
)
@AutoConfigureMockMvc
class IngestionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private IngestionService ingestionService;

    @Test
    @DisplayName("GET /api/v1/ingestion/sources returns list of registered sources with operational health")
    void shouldReturnIngestionSourceStatuses() throws Exception {
        List<SourceStatusResponse> mockStatuses = List.of(
                new SourceStatusResponse(
                        "usgs-earthquakes",
                        "U.S. Geological Survey (USGS)",
                        true,
                        Instant.now(),
                        Instant.now(),
                        "SUCCESS",
                        null,
                        45,
                        10,
                        0
                ),
                new SourceStatusResponse(
                        "gdacs-disasters",
                        "Global Disaster Alert & Coordination System (GDACS)",
                        true,
                        Instant.now(),
                        Instant.now(),
                        "SUCCESS",
                        null,
                        18,
                        4,
                        0
                )
        );

        when(ingestionService.getSourceStatuses()).thenReturn(mockStatuses);

        mockMvc.perform(get("/api/v1/ingestion/sources")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].sourceId", containsInAnyOrder("usgs-earthquakes", "gdacs-disasters")))
                .andExpect(jsonPath("$[0].sourceName", notNullValue()))
                .andExpect(jsonPath("$[0].enabled", is(true)))
                .andExpect(jsonPath("$[0].lastStatus", is("SUCCESS")));
    }

    @Test
    @DisplayName("POST /api/v1/ingestion/sources/{sourceId}/trigger executes on-demand ingestion")
    void shouldTriggerOnDemandIngestion() throws Exception {
        IngestionService.IngestionResult mockResult = new IngestionService.IngestionResult(
                "usgs-earthquakes", 12, 3, 0, "SUCCESS", null);

        when(ingestionService.ingestFromSource("usgs-earthquakes")).thenReturn(mockResult);

        mockMvc.perform(post("/api/v1/ingestion/sources/usgs-earthquakes/trigger")
                        .header("Authorization", "Bearer test-admin-key-12345")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sourceId", is("usgs-earthquakes")))
                .andExpect(jsonPath("$.newEventsCount", is(12)))
                .andExpect(jsonPath("$.status", is("SUCCESS")));
    }

    @Test
    @DisplayName("POST /api/v1/ingestion/sources/{sourceId}/trigger returns 400 for unknown source")
    void shouldReturn400ForUnknownSource() throws Exception {
        when(ingestionService.ingestFromSource("unknown-nonexistent-feed"))
                .thenThrow(new IllegalArgumentException("Unknown ingestion source: unknown-nonexistent-feed"));

        mockMvc.perform(post("/api/v1/ingestion/sources/unknown-nonexistent-feed/trigger")
                        .header("Authorization", "Bearer test-admin-key-12345")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.error", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message", containsString("Unknown ingestion source")));
    }

    @Test
    @DisplayName("POST /api/v1/ingestion/sources/{sourceId}/trigger should return 401 without admin credentials")
    void shouldReturn401WithoutAdminCredentials() throws Exception {
        mockMvc.perform(post("/api/v1/ingestion/sources/usgs-earthquakes/trigger")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/ingestion/sources/{sourceId}/trigger should return 401 with invalid admin key")
    void shouldReturn401WithInvalidAdminKey() throws Exception {
        mockMvc.perform(post("/api/v1/ingestion/sources/usgs-earthquakes/trigger")
                        .header("Authorization", "Bearer wrong-key")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /api/v1/ingestion/sources remains public without credentials")
    void shouldReturnIngestionSourceStatusesPublic() throws Exception {
        List<SourceStatusResponse> mockStatuses = List.of(
                new SourceStatusResponse(
                        "usgs-earthquakes",
                        "U.S. Geological Survey (USGS)",
                        true,
                        Instant.now(),
                        Instant.now(),
                        "SUCCESS",
                        null,
                        45,
                        10,
                        0
                )
        );

        when(ingestionService.getSourceStatuses()).thenReturn(mockStatuses);

        mockMvc.perform(get("/api/v1/ingestion/sources")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }
}
