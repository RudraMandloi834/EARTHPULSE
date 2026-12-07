package com.earthpulse.api.events;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class EventControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /api/v1/events returns paginated envelope with HTTP 200")
    void shouldReturnPaginatedEvents() throws Exception {
        mockMvc.perform(get("/api/v1/events")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(greaterThanOrEqualTo(6))))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(6)))
                .andExpect(jsonPath("$.content[0].id", notNullValue()))
                .andExpect(jsonPath("$.content[0].title", notNullValue()))
                .andExpect(jsonPath("$.content[0].latitude", notNullValue()))
                .andExpect(jsonPath("$.content[0].longitude", notNullValue()))
                .andExpect(jsonPath("$.content[0].isSimulatedDemo", notNullValue()));
    }

    @Test
    @DisplayName("GET /api/v1/events?category=disaster filters by category")
    void shouldFilterEventsByCategory() throws Exception {
        mockMvc.perform(get("/api/v1/events")
                        .param("category", "disaster")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.content[*].category", everyItem(is("disaster"))));
    }

    @Test
    @DisplayName("GET /api/v1/events/{id} returns single event when found")
    void shouldReturnSingleEventById() throws Exception {
        mockMvc.perform(get("/api/v1/events/demo-evt-001")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id", is("demo-evt-001")))
                .andExpect(jsonPath("$.title", containsString("Reykjanes")))
                .andExpect(jsonPath("$.category", is("disaster")))
                .andExpect(jsonPath("$.latitude", closeTo(63.88, 0.01)))
                .andExpect(jsonPath("$.longitude", closeTo(-22.44, 0.01)))
                .andExpect(jsonPath("$.isSimulatedDemo", is(true)))
                .andExpect(jsonPath("$.lifecycleStatus", notNullValue()))
                .andExpect(jsonPath("$.veracity", is("confirmed")));
    }

    @Test
    @DisplayName("GET /api/v1/events/{id} returns 404 with structured error when not found")
    void shouldReturn404ForNonexistentEvent() throws Exception {
        mockMvc.perform(get("/api/v1/events/nonexistent-id-999")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.error", is("NOT_FOUND")))
                .andExpect(jsonPath("$.message", is("Event with id 'nonexistent-id-999' not found")))
                .andExpect(jsonPath("$.path", is("/api/v1/events/nonexistent-id-999")))
                .andExpect(jsonPath("$.timestamp", notNullValue()));
    }

    @Test
    @DisplayName("GET /api/v1/events/viewport returns spatial intersection with bounding box")
    void shouldReturnEventsInViewport() throws Exception {
        // Iceland bounding box: west=-25.0, south=63.0, east=-20.0, north=66.0
        mockMvc.perform(get("/api/v1/events/viewport")
                        .param("west", "-25.0")
                        .param("south", "63.0")
                        .param("east", "-20.0")
                        .param("north", "66.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is("demo-evt-001")))
                .andExpect(jsonPath("$[0].category", is("disaster")));
    }

    @Test
    @DisplayName("GET /api/v1/events/viewport returns empty list when viewport has no events")
    void shouldReturnEmptyListForEmptyViewport() throws Exception {
        // Middle of South Pacific with no demo events
        mockMvc.perform(get("/api/v1/events/viewport")
                        .param("west", "-130.0")
                        .param("south", "-60.0")
                        .param("east", "-120.0")
                        .param("north", "-50.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("GET /api/v1/events/viewport supports antimeridian crossing (west > east)")
    void shouldSupportAntimeridianCrossingViewport() throws Exception {
        // Spanning 170°E to -160°W across Date Line
        mockMvc.perform(get("/api/v1/events/viewport")
                        .param("west", "170.0")
                        .param("south", "-40.0")
                        .param("east", "-160.0")
                        .param("north", "40.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("GET /api/v1/events/viewport returns 400 when south > north")
    void shouldRejectInvertedLatitudeViewport() throws Exception {
        mockMvc.perform(get("/api/v1/events/viewport")
                        .param("west", "10.0")
                        .param("south", "50.0")
                        .param("east", "20.0")
                        .param("north", "30.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.error", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message", containsString("south (50.0000) cannot be greater than north (30.0000)")));
    }

    @Test
    @DisplayName("GET /api/v1/events/viewport returns 400 when coordinate exceeds valid ranges")
    void shouldRejectOutOfRangeCoordinates() throws Exception {
        mockMvc.perform(get("/api/v1/events/viewport")
                        .param("west", "-190.0")
                        .param("south", "0.0")
                        .param("east", "10.0")
                        .param("north", "20.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.error", is("VALIDATION_FAILED")));
    }

    @Test
    @DisplayName("GET /api/v1/categories returns list of supported categories")
    void shouldReturnSupportedCategories() throws Exception {
        mockMvc.perform(get("/api/v1/categories")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[*].key", containsInAnyOrder("disaster", "weather", "space", "transport", "security")));
    }

    @Test
    @DisplayName("GET /api/v1/events/summary returns authentic aggregated situation telemetry")
    void shouldReturnEventSummary() throws Exception {
        mockMvc.perform(get("/api/v1/events/summary")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.totalEvents", greaterThanOrEqualTo(6)))
                .andExpect(jsonPath("$.simulatedEventsCount", greaterThanOrEqualTo(6)))
                .andExpect(jsonPath("$.activeDisastersCount", greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.criticalCount", greaterThanOrEqualTo(1)));
    }

    @Test
    @DisplayName("GET /api/v1/events filters by severity")
    void shouldFilterEventsBySeverity() throws Exception {
        mockMvc.perform(get("/api/v1/events")
                        .param("severity", "critical")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.content[*].severity", everyItem(is("critical"))));
    }

    @Test
    @DisplayName("GET /api/v1/events filters by isSimulatedDemo")
    void shouldFilterEventsBySimulatedDemo() throws Exception {
        mockMvc.perform(get("/api/v1/events")
                        .param("isSimulatedDemo", "true")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(greaterThanOrEqualTo(6))))
                .andExpect(jsonPath("$.content[*].isSimulatedDemo", everyItem(is(true))));
    }
}
