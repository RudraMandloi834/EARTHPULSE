package com.earthpulse.api.archive.controller;

import com.earthpulse.api.archive.dto.ArchiveArticleDto;
import com.earthpulse.api.archive.dto.ArchiveStatsDto;
import com.earthpulse.api.archive.dto.EventArchiveRelationDto;
import com.earthpulse.api.archive.service.HistoricalArchiveService;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ProcessingStatus;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class HistoricalArchiveControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private HistoricalArchiveService archiveService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ArchiveArticleDto createSampleArticleDto(UUID id) {
        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(id);
        entity.setCollectedArticleId(UUID.randomUUID());
        entity.setSourceId(UUID.randomUUID());
        entity.setPublisherId(UUID.randomUUID());
        entity.setCanonicalUrl("https://www.thehindu.com/news/national/article-sample.html");
        entity.setTitle("ISRO launches solar observatory mission");
        entity.setSummary("India's space agency successfully injected the Aditya-L1 solar observatory into halo orbit.");
        entity.setNormalizedPublishedAt(Instant.parse("2026-11-10T12:00:00Z"));
        entity.setPublishedAtConfidence("HIGH");
        entity.setPublishedAtSource("RSS_PUBDATE");

        com.earthpulse.api.collection.entity.CollectedArticleEntity collected = new com.earthpulse.api.collection.entity.CollectedArticleEntity();
        collected.setCollectedAt(Instant.parse("2026-11-10T12:05:00Z"));
        entity.setCollectedArticle(collected);

        entity.setProcessedAt(Instant.parse("2026-11-10T12:06:00Z"));
        entity.setLanguage("en");
        entity.setLanguageConfidence(1.0);
        entity.setEnglish(true);
        entity.setPrimaryCategory("SCIENCE_TECHNOLOGY");
        entity.setPrimaryCategoryConfidence(0.92);
        entity.setCountry("India");
        entity.setCountryCode("IN");
        entity.setStateProvince("Andhra Pradesh");
        entity.setCity("Sriharikota");
        entity.setLatitude(13.7199);
        entity.setLongitude(80.2304);
        entity.setGeographicConfidence(0.95);
        entity.setGeographicScope("NATIONAL");
        entity.setExactDuplicate(false);
        entity.setSyndicated(false);
        entity.setProcessingStatus("PROCESSED");

        PublisherEntity pub = new PublisherEntity();
        pub.setId(entity.getPublisherId());
        pub.setName("The Hindu");
        pub.setCanonicalDomain("thehindu.com");
        pub.setCountry("India");
        entity.setPublisher(pub);

        return ArchiveArticleDto.fromEntity(entity, objectMapper);
    }

    @Test
    @DisplayName("GET /api/v1/archive/articles should return paginated historical articles")
    void testSearchArticles() throws Exception {
        UUID articleId = UUID.randomUUID();
        ArchiveArticleDto dto = createSampleArticleDto(articleId);
        given(archiveService.search(any())).willReturn(new PageImpl<>(List.of(dto)));

        mockMvc.perform(get("/api/v1/archive/articles")
                        .param("countryCode", "IN")
                        .param("category", "SCIENCE_TECHNOLOGY")
                        .param("timePreset", "30d")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id", is(articleId.toString())))
                .andExpect(jsonPath("$.content[0].publisherName", is("The Hindu")))
                .andExpect(jsonPath("$.content[0].primaryCategory", is("SCIENCE_TECHNOLOGY")))
                .andExpect(jsonPath("$.totalElements", is(1)));
    }

    @Test
    @DisplayName("GET /api/v1/archive/articles/{id} should return article by ID")
    void testGetArticleByIdFound() throws Exception {
        UUID articleId = UUID.randomUUID();
        ArchiveArticleDto dto = createSampleArticleDto(articleId);
        given(archiveService.getArticleById(articleId)).willReturn(Optional.of(dto));

        mockMvc.perform(get("/api/v1/archive/articles/" + articleId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(articleId.toString())))
                .andExpect(jsonPath("$.title", is("ISRO launches solar observatory mission")))
                .andExpect(jsonPath("$.country", is("India")));
    }

    @Test
    @DisplayName("GET /api/v1/archive/articles/{id} should return 404 when not found")
    void testGetArticleByIdNotFound() throws Exception {
        UUID articleId = UUID.randomUUID();
        given(archiveService.getArticleById(articleId)).willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/archive/articles/" + articleId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /api/v1/archive/articles/syndication/{clusterId} should return clustered coverage")
    void testGetArticlesBySyndicationCluster() throws Exception {
        String clusterId = "syn_pti_12345";
        ArchiveArticleDto dto = createSampleArticleDto(UUID.randomUUID());
        given(archiveService.getArticlesBySyndicationCluster(clusterId)).willReturn(List.of(dto));

        mockMvc.perform(get("/api/v1/archive/articles/syndication/" + clusterId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].title", is("ISRO launches solar observatory mission")));
    }

    @Test
    @DisplayName("GET /api/v1/archive/events/{eventId}/articles should return correlated articles")
    void testGetArticlesRelatedToEvent() throws Exception {
        String eventId = "usgs-quake-01";
        ArchiveArticleDto dto = createSampleArticleDto(UUID.randomUUID());
        EventArchiveRelationDto relationDto = new EventArchiveRelationDto(
                eventId,
                "Major earthquake shakes coastline",
                "DISASTER",
                "HIGH",
                13.0,
                80.0,
                Instant.now(),
                100.0,
                48,
                List.of(dto),
                1,
                1,
                0
        );

        given(archiveService.getArticlesRelatedToEvent(eq(eventId), any(), any()))
                .willReturn(Optional.of(relationDto));

        mockMvc.perform(get("/api/v1/archive/events/" + eventId + "/articles")
                        .param("radiusKm", "100.0")
                        .param("timeWindowHours", "48")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId", is(eventId)))
                .andExpect(jsonPath("$.totalCorrelatedArticles", is(1)))
                .andExpect(jsonPath("$.correlatedArticles", hasSize(1)));
    }

    @Test
    @DisplayName("GET /api/v1/archive/events/{eventId}/articles should return 404 when event not found")
    void testGetArticlesRelatedToEventNotFound() throws Exception {
        String eventId = "non-existent-event";
        given(archiveService.getArticlesRelatedToEvent(eq(eventId), any(), any()))
                .willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/archive/events/" + eventId + "/articles")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /api/v1/archive/stats should return real-time archive telemetry")
    void testGetArchiveStats() throws Exception {
        ArchiveStatsDto statsDto = new ArchiveStatsDto(
                180L,
                180L,
                0L,
                0L,
                0L,
                10L,
                2L,
                5.5,
                Instant.now().minusSeconds(86400),
                Instant.now(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Instant.now()
        );

        given(archiveService.getArchiveStats()).willReturn(statsDto);

        mockMvc.perform(get("/api/v1/archive/stats")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCollectedArticles", is(180)))
                .andExpect(jsonPath("$.totalProcessedArticles", is(180)))
                .andExpect(jsonPath("$.pendingProcessingCount", is(0)));
    }

    @Test
    @DisplayName("GET /api/v1/archive/geo/bounding-box should perform spatial bounding query")
    void testGetArticlesInBoundingBox() throws Exception {
        ArchiveArticleDto dto = createSampleArticleDto(UUID.randomUUID());
        given(archiveService.search(any())).willReturn(new PageImpl<>(List.of(dto)));

        mockMvc.perform(get("/api/v1/archive/geo/bounding-box")
                        .param("minLat", "10.0")
                        .param("minLon", "70.0")
                        .param("maxLat", "20.0")
                        .param("maxLon", "85.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements", is(1)));
    }

    @Test
    @DisplayName("GET /api/v1/archive/geo/radius should perform spatial radius query")
    void testGetArticlesInRadius() throws Exception {
        ArchiveArticleDto dto = createSampleArticleDto(UUID.randomUUID());
        given(archiveService.search(any())).willReturn(new PageImpl<>(List.of(dto)));

        mockMvc.perform(get("/api/v1/archive/geo/radius")
                        .param("lat", "13.0827")
                        .param("lon", "80.2707")
                        .param("radiusKm", "50.0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements", is(1)));
    }
}
