package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.CollectedArticleDto;
import com.earthpulse.api.collection.dto.CollectionMetricsDto;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.service.CollectionCoordinator;
import com.earthpulse.api.collection.service.CollectionLeaseService;
import com.earthpulse.api.collection.service.CollectionMetricsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        properties = "earthpulse.admin.api-key=test-admin-key-12345"
)
@AutoConfigureMockMvc
class CollectionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CollectionCoordinator coordinator;

    @MockBean
    private CollectionLeaseService leaseService;

    @MockBean
    private CollectionMetricsService metricsService;

    @MockBean
    private CollectedArticleRepository articleRepository;

    private static final String ADMIN_HEADER = "Authorization: Bearer test-admin-key-12345";

    @Test
    @DisplayName("GET /api/v1/collection/status should return operational status and metrics")
    void testGetStatus() throws Exception {
        given(leaseService.countDueSources()).willReturn(5L);
        given(coordinator.isRunning()).willReturn(false);

        CollectionMetricsDto latestMetrics = new CollectionMetricsDto(
                UUID.randomUUID(),
                CollectionExecutionMode.SCHEDULED,
                CollectionRunStatus.COMPLETED,
                5, 5, 4, 1, 0,
                30, 28, 2, 0, 0,
                150.0, 300, 1200,
                Instant.now().minusSeconds(10),
                Instant.now()
        );
        given(metricsService.getLatestMetrics()).willReturn(Optional.of(latestMetrics));

        mockMvc.perform(get("/api/v1/collection/status")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionMode").value("NONE"))
                .andExpect(jsonPath("$.workerRunning").value(false))
                .andExpect(jsonPath("$.dueSources").value(5))
                .andExpect(jsonPath("$.globalConcurrency").isNumber())
                .andExpect(jsonPath("$.latestRun.sourcesAttempted").value(5))
                .andExpect(jsonPath("$.latestRun.articlesDiscovered").value(30));
    }

    @Test
    @DisplayName("GET /api/v1/collection/runs should return historical runs list")
    void testGetRuns() throws Exception {
        CollectionMetricsDto run = new CollectionMetricsDto(
                UUID.randomUUID(),
                CollectionExecutionMode.SCHEDULED,
                CollectionRunStatus.COMPLETED,
                2, 2, 2, 0, 0,
                10, 10, 0, 0, 0,
                100.0, 200, 500,
                Instant.now().minusSeconds(60),
                Instant.now()
        );
        given(metricsService.getRecentRuns(any())).willReturn(List.of(run));

        mockMvc.perform(get("/api/v1/collection/runs")
                        .param("page", "0")
                        .param("size", "10")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sourcesDue").value(2))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));
    }

    @Test
    @DisplayName("POST /api/v1/collection/trigger should accept asynchronous batch trigger")
    void testTriggerAsync() throws Exception {
        mockMvc.perform(post("/api/v1/collection/trigger")
                        .header("Authorization", "Bearer test-admin-key-12345")
                        .param("batchSize", "5")
                        .param("maxDurationSeconds", "30")
                        .param("async", "true")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.batchSize").value(5))
                .andExpect(jsonPath("$.maxDurationSeconds").value(30));
    }

    @Test
    @DisplayName("POST /api/v1/collection/trigger should return 401 without admin credentials")
    void testTriggerMissingCredentials() throws Exception {
        mockMvc.perform(post("/api/v1/collection/trigger")
                        .param("batchSize", "5")
                        .param("maxDurationSeconds", "30")
                        .param("async", "true")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/collection/trigger should return 401 with invalid admin key")
    void testTriggerInvalidCredentials() throws Exception {
        mockMvc.perform(post("/api/v1/collection/trigger")
                        .header("Authorization", "Bearer wrong-key")
                        .param("batchSize", "5")
                        .param("maxDurationSeconds", "30")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/collection/trigger should execute synchronously when requested")
    void testTriggerSync() throws Exception {
        CollectionRunEntity runEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-test");
        runEntity.setId(UUID.randomUUID());
        runEntity.complete(CollectionRunStatus.COMPLETED);

        given(coordinator.runScheduledBatch(anyInt(), anyInt())).willReturn(runEntity);

        mockMvc.perform(post("/api/v1/collection/trigger")
                        .header("Authorization", "Bearer test-admin-key-12345")
                        .param("batchSize", "5")
                        .param("maxDurationSeconds", "30")
                        .param("async", "false")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("GET /api/v1/collection/articles should return paginated collected articles")
    void testGetArticles() throws Exception {
        given(articleRepository.findAllByOrderByCollectedAtDesc(any())).willReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/v1/collection/articles")
                        .param("page", "0")
                        .param("size", "20")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}
