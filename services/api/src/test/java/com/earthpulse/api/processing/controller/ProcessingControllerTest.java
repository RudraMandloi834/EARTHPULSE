package com.earthpulse.api.processing.controller;

import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.ProcessingRunMetricsDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.service.ProcessingCoordinator;
import com.earthpulse.api.processing.service.ProcessingLeaseService;
import com.earthpulse.api.processing.service.ProcessingMetricsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Collections;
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

@SpringBootTest
@AutoConfigureMockMvc
class ProcessingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ProcessingCoordinator coordinator;

    @MockBean
    private ProcessingLeaseService leaseService;

    @MockBean
    private ProcessingMetricsService metricsService;

    @MockBean
    private ProcessedArticleRepository processedRepository;

    @MockBean
    private CollectedArticleRepository collectedRepository;

    @Test
    @DisplayName("GET /api/v1/processing/status should return pipeline operational status")
    void testGetStatus() throws Exception {
        given(collectedRepository.count()).willReturn(180L);
        given(processedRepository.count()).willReturn(150L);
        given(leaseService.countDueArticles()).willReturn(30L);
        given(processedRepository.countByProcessingStatus("FAILED")).willReturn(0L);
        given(processedRepository.countByProcessingStatus("REVIEW_REQUIRED")).willReturn(5L);
        given(processedRepository.countByIsSyndicatedTrue()).willReturn(12L);

        ProcessingRunMetricsDto latestRun = new ProcessingRunMetricsDto(
                UUID.randomUUID(), "proc-worker-test", "COMPLETED",
                50, 50, 0, 2, 4, 1200L, null,
                Instant.now().minusSeconds(60), Instant.now()
        );
        given(metricsService.getLatestRun()).willReturn(Optional.of(latestRun));

        mockMvc.perform(get("/api/v1/processing/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode", is("NONE")))
                .andExpect(jsonPath("$.totalCollected", is(180)))
                .andExpect(jsonPath("$.totalProcessed", is(150)))
                .andExpect(jsonPath("$.pendingCount", is(30)))
                .andExpect(jsonPath("$.reviewRequiredCount", is(5)))
                .andExpect(jsonPath("$.syndicatedCount", is(12)))
                .andExpect(jsonPath("$.latestRun.status", is("COMPLETED")));
    }

    @Test
    @DisplayName("GET /api/v1/processing/runs should return historical execution runs")
    void testGetRuns() throws Exception {
        ProcessingRunMetricsDto run1 = new ProcessingRunMetricsDto(
                UUID.randomUUID(), "proc-worker-test", "COMPLETED",
                25, 25, 0, 1, 2, 850L, null,
                Instant.now().minusSeconds(120), Instant.now().minusSeconds(60)
        );
        given(metricsService.getRecentRuns(anyInt())).willReturn(List.of(run1));

        mockMvc.perform(get("/api/v1/processing/runs?limit=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].workerId", is("proc-worker-test")))
                .andExpect(jsonPath("$[0].articlesProcessed", is(25)));
    }

    @Test
    @DisplayName("POST /api/v1/processing/trigger synchronous execution")
    void testTriggerSync() throws Exception {
        ProcessingRunMetricsDto run = new ProcessingRunMetricsDto(
                UUID.randomUUID(), "proc-worker-sync", "COMPLETED",
                10, 10, 0, 0, 1, 400L, null,
                Instant.now().minusSeconds(5), Instant.now()
        );
        given(coordinator.runProcessingBatch(anyInt(), anyInt())).willReturn(run);

        mockMvc.perform(post("/api/v1/processing/trigger?batchSize=10&maxDurationSeconds=30&async=false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("COMPLETED")))
                .andExpect(jsonPath("$.metrics.articlesProcessed", is(10)));
    }

    @Test
    @DisplayName("POST /api/v1/processing/trigger asynchronous execution returns 202 Accepted")
    void testTriggerAsync() throws Exception {
        mockMvc.perform(post("/api/v1/processing/trigger?batchSize=10&async=true"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("ACCEPTED")));
    }

    @Test
    @DisplayName("GET /api/v1/processing/articles returns paginated processed intelligence")
    void testGetArticles() throws Exception {
        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(UUID.randomUUID());
        entity.setTitle("ISRO launches satellite");
        entity.setPrimaryCategory("SCIENCE_SPACE");
        entity.setCountry("India");
        entity.setCountryCode("IN");
        entity.setGeographicScope("NATIONAL");
        entity.setProcessingStatus("PROCESSED");
        entity.setNormalizedPublishedAt(Instant.now());

        given(processedRepository.findAll(any(Specification.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(entity)));

        mockMvc.perform(get("/api/v1/processing/articles?category=SCIENCE_SPACE&countryCode=IN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].title", is("ISRO launches satellite")))
                .andExpect(jsonPath("$.content[0].primaryCategory", is("SCIENCE_SPACE")))
                .andExpect(jsonPath("$.content[0].countryCode", is("IN")));
    }
}
