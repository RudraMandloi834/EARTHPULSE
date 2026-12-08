package com.earthpulse.api.publisher;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.publisher.dto.*;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.service.PublisherRegistryService;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        properties = "earthpulse.admin.api-key=test-admin-key-12345"
)
@AutoConfigureMockMvc
class PublisherControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private PublisherRegistryService registryService;

    @Test
    @DisplayName("GET /api/v1/publishers returns 200 with paged publisher list")
    void shouldReturnPagedPublishers() throws Exception {
        UUID id = UUID.randomUUID();
        PublisherEntity entity = new PublisherEntity(
                "The Hindu", "thehindu.com", "https://www.thehindu.com",
                "India", "IN", "South Asia", "en",
                PublisherType.NATIONAL_NEWSPAPER, CoverageScope.NATIONAL, "Politics, National, Business"
        );
        entity.setId(id);
        entity.setEligibilityStatus(PolicyEligibility.ALLOWED);
        entity.setHealthStatus(HealthStatus.HEALTHY);

        PublisherDto publisher = PublisherDto.fromEntity(entity);
        PagedResponse<PublisherDto> paged = PagedResponse.of(List.of(publisher), 0, 20);

        given(registryService.getPublishers(
                any(), any(), any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), anyString(), anyString()
        )).willReturn(paged);

        mockMvc.perform(get("/api/v1/publishers")
                        .param("country", "India")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name", is("The Hindu")))
                .andExpect(jsonPath("$.content[0].canonicalDomain", is("thehindu.com")))
                .andExpect(jsonPath("$.content[0].eligibilityStatus", is("allowed")))
                .andExpect(jsonPath("$.totalElements", is(1)));
    }

    @Test
    @DisplayName("GET /api/v1/publishers/summary returns 200 with aggregate metrics")
    void shouldReturnPublisherSummary() throws Exception {
        PublisherSummaryDto summary = new PublisherSummaryDto(
                25L,
                24L,
                20L,
                1L,
                4L,
                55L,
                2L,
                Map.of("India", 14L, "International", 11L),
                Map.of("rss", 50L, "atom", 7L)
        );

        given(registryService.getSummary()).willReturn(summary);

        mockMvc.perform(get("/api/v1/publishers/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPublishers", is(25)))
                .andExpect(jsonPath("$.allowedPublishers", is(20)))
                .andExpect(jsonPath("$.publishersByCountry.India", is(14)))
                .andExpect(jsonPath("$.sourcesByMethod.rss", is(50)));
    }

    @Test
    @DisplayName("GET /api/v1/publishers/{id} returns 200 for existing publisher and 404 if missing")
    void shouldReturnPublisherByIdOrNotFound() throws Exception {
        UUID existingId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();

        PublisherEntity entity = new PublisherEntity(
                "BBC News", "bbc.co.uk", "https://www.bbc.com",
                "United Kingdom", "GB", "Europe", "en",
                PublisherType.BROADCASTER, CoverageScope.GLOBAL, "World, Politics, Technology"
        );
        entity.setId(existingId);
        entity.setEligibilityStatus(PolicyEligibility.ALLOWED);
        entity.setHealthStatus(HealthStatus.HEALTHY);

        PublisherDto publisher = PublisherDto.fromEntity(entity);

        given(registryService.getPublisherById(existingId)).willReturn(Optional.of(publisher));
        given(registryService.getPublisherById(missingId)).willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/publishers/{id}", existingId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("BBC News")))
                .andExpect(jsonPath("$.canonicalDomain", is("bbc.co.uk")));

        mockMvc.perform(get("/api/v1/publishers/{id}", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", is("NOT_FOUND")));
    }

    @Test
    @DisplayName("GET /api/v1/publishers/{id}/sources returns 200 with list of sources")
    void shouldReturnPublisherSources() throws Exception {
        UUID publisherId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();

        PublisherEntity entity = new PublisherEntity(
                "BBC News", "bbc.co.uk", "https://www.bbc.com",
                "United Kingdom", "GB", "Europe", "en",
                PublisherType.BROADCASTER, CoverageScope.GLOBAL, "World"
        );
        entity.setId(publisherId);

        PublisherSourceEntity srcEntity = new PublisherSourceEntity(
                entity, "BBC World", AccessMethod.RSS, "https://feeds.bbci.co.uk/news/world/rss.xml", "World"
        );
        srcEntity.setId(sourceId);
        srcEntity.setEligibilityStatus(PolicyEligibility.ALLOWED);
        srcEntity.setHealthStatus(HealthStatus.HEALTHY);

        PublisherSourceDto sourceDto = PublisherSourceDto.fromEntity(srcEntity);

        given(registryService.getSourcesByPublisherId(publisherId)).willReturn(List.of(sourceDto));

        mockMvc.perform(get("/api/v1/publishers/{id}/sources", publisherId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sourceName", is("BBC World")))
                .andExpect(jsonPath("$[0].sourceType", is("rss")));
    }

    @Test
    @DisplayName("GET /api/v1/publishers/{id}/health returns 200 with health details")
    void shouldReturnPublisherHealth() throws Exception {
        UUID publisherId = UUID.randomUUID();
        PublisherHealthDto healthDto = new PublisherHealthDto(
                publisherId,
                "DW",
                "dw.com",
                HealthStatus.HEALTHY,
                Instant.now(),
                List.of(new PublisherHealthDto.SourceHealthItemDto(
                        UUID.randomUUID(),
                        "Top Stories",
                        AccessMethod.RSS,
                        "https://rss.dw.com/rdf/rss-en-all",
                        HealthStatus.HEALTHY,
                        Instant.now(),
                        Instant.now(),
                        0,
                        false,
                        null,
                        200,
                        320L,
                        null
                ))
        );

        given(registryService.getPublisherHealth(publisherId)).willReturn(healthDto);

        mockMvc.perform(get("/api/v1/publishers/{id}/health", publisherId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publisherName", is("DW")))
                .andExpect(jsonPath("$.overallHealth", is("healthy")))
                .andExpect(jsonPath("$.sources[0].lastHttpStatus", is(200)));
    }

    @Test
    @DisplayName("POST /api/v1/publishers/discover performs discovery and returns candidate feeds")
    void shouldDiscoverPublisher() throws Exception {
        DiscoverPublisherRequest request = new DiscoverPublisherRequest(
                "https://thehindu.com",
                "The Hindu",
                "India",
                "IN",
                "South Asia",
                PublisherType.NATIONAL_NEWSPAPER,
                CoverageScope.NATIONAL,
                "Politics, National",
                false
        );

        DiscoverPublisherRequest.DiscoveryResult result = new DiscoverPublisherRequest.DiscoveryResult(
                UUID.randomUUID(),
                "thehindu.com",
                "https://thehindu.com",
                "The Hindu",
                PolicyEligibility.ALLOWED,
                "Permitted syndication",
                List.of(new DiscoverPublisherRequest.DiscoveredSourceItem(
                        "National News",
                        AccessMethod.RSS,
                        "https://thehindu.com/news/national/feeder/default.rss",
                        "National",
                        PolicyEligibility.ALLOWED,
                        "Robots allowed"
                )),
                false
        );

        given(registryService.discoverPublisher(any(DiscoverPublisherRequest.class))).willReturn(result);

        mockMvc.perform(post("/api/v1/publishers/discover")
                        .header("Authorization", "Bearer test-admin-key-12345")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canonicalDomain", is("thehindu.com")))
                .andExpect(jsonPath("$.overallEligibility", is("allowed")))
                .andExpect(jsonPath("$.discoveredSources", hasSize(1)));
    }

    @Test
    @DisplayName("POST /api/v1/publishers/{id}/disable deactivates publisher")
    void shouldDisablePublisher() throws Exception {
        UUID publisherId = UUID.randomUUID();
        PublisherEntity entity = new PublisherEntity(
                "Defunct Publisher", "defunct.com", "https://defunct.com",
                "India", "IN", null, "en",
                PublisherType.DIGITAL_NATIVE, CoverageScope.LOCAL, null
        );
        entity.setId(publisherId);
        entity.setActive(false);
        entity.setEligibilityStatus(PolicyEligibility.DISABLED);
        entity.setHealthStatus(HealthStatus.UNAVAILABLE);

        PublisherDto disabledDto = PublisherDto.fromEntity(entity);

        given(registryService.disablePublisher(publisherId)).willReturn(disabledDto);

        mockMvc.perform(post("/api/v1/publishers/{id}/disable", publisherId)
                        .header("Authorization", "Bearer test-admin-key-12345"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)))
                .andExpect(jsonPath("$.eligibilityStatus", is("disabled")));
    }

    @Test
    @DisplayName("POST /api/v1/publishers/discover should return 401 without admin credentials")
    void shouldReturn401DiscoverWithoutCredentials() throws Exception {
        DiscoverPublisherRequest request = new DiscoverPublisherRequest(
                "https://thehindu.com", "The Hindu", "India", "IN",
                "South Asia", PublisherType.NATIONAL_NEWSPAPER,
                CoverageScope.NATIONAL, "Politics, National", false
        );

        mockMvc.perform(post("/api/v1/publishers/discover")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/publishers/discover should return 401 with invalid admin key")
    void shouldReturn401DiscoverWithInvalidKey() throws Exception {
        DiscoverPublisherRequest request = new DiscoverPublisherRequest(
                "https://thehindu.com", "The Hindu", "India", "IN",
                "South Asia", PublisherType.NATIONAL_NEWSPAPER,
                CoverageScope.NATIONAL, "Politics, National", false
        );

        mockMvc.perform(post("/api/v1/publishers/discover")
                        .header("Authorization", "Bearer wrong-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/publishers/{id}/disable should return 401 without admin credentials")
    void shouldReturn401DisableWithoutCredentials() throws Exception {
        UUID publisherId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/publishers/{id}/disable", publisherId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/publishers/{id}/recheck should return 401 without admin credentials")
    void shouldReturn401RecheckWithoutCredentials() throws Exception {
        UUID publisherId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/publishers/{id}/recheck", publisherId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/v1/publishers/{id}/recheck should succeed with valid admin key")
    void shouldRecheckPublisherWithCredentials() throws Exception {
        UUID publisherId = UUID.randomUUID();
        PublisherDto publisherDto = PublisherDto.fromEntity(new PublisherEntity(
                "Test Publisher", "test.com", "https://test.com",
                "India", "IN", null, "en",
                PublisherType.DIGITAL_NATIVE, CoverageScope.LOCAL, null
        ));

        given(registryService.recheckPublisher(publisherId)).willReturn(publisherDto);

        mockMvc.perform(post("/api/v1/publishers/{id}/recheck", publisherId)
                        .header("Authorization", "Bearer test-admin-key-12345"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /api/v1/publishers remains public without credentials")
    void shouldReturnPagedPublishersPublic() throws Exception {
        UUID id = UUID.randomUUID();
        PublisherEntity entity = new PublisherEntity(
                "The Hindu", "thehindu.com", "https://www.thehindu.com",
                "India", "IN", "South Asia", "en",
                PublisherType.NATIONAL_NEWSPAPER, CoverageScope.NATIONAL, "Politics, National, Business"
        );
        entity.setId(id);
        entity.setEligibilityStatus(PolicyEligibility.ALLOWED);
        entity.setHealthStatus(HealthStatus.HEALTHY);

        PublisherDto publisher = PublisherDto.fromEntity(entity);
        PagedResponse<PublisherDto> paged = PagedResponse.of(List.of(publisher), 0, 20);

        given(registryService.getPublishers(
                any(), any(), any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt(), anyString(), anyString()
        )).willReturn(paged);

        mockMvc.perform(get("/api/v1/publishers")
                        .param("country", "India")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk());
    }
}
