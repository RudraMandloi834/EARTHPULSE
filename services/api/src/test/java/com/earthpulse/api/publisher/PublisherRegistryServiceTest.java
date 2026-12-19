package com.earthpulse.api.publisher;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.dto.PublisherDto;
import com.earthpulse.api.publisher.dto.PublisherSummaryDto;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.repository.PublisherHealthCheckRepository;
import com.earthpulse.api.publisher.repository.PublisherPolicyCheckRepository;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import com.earthpulse.api.publisher.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PublisherRegistryServiceTest {

    @Mock
    private PublisherRepository publisherRepository;

    @Mock
    private PublisherSourceRepository sourceRepository;

    @Mock
    private PublisherPolicyCheckRepository policyCheckRepository;

    @Mock
    private PublisherHealthCheckRepository healthCheckRepository;

    @Mock
    private SafeUrlValidator safeUrlValidator;

    @Mock
    private SourcePolicyEngine policyEngine;

    @Mock
    private FeedAutodiscoveryService autodiscoveryService;

    @Mock
    private SourceHealthMonitor healthMonitor;

    private PublisherSeedCatalog seedCatalog;
    private PublisherRegistryProperties properties;
    private PublisherRegistryService registryService;

    @BeforeEach
    void setUp() {
        seedCatalog = new PublisherSeedCatalog();
        properties = new PublisherRegistryProperties();
        registryService = new PublisherRegistryService(
                publisherRepository,
                sourceRepository,
                policyCheckRepository,
                healthCheckRepository,
                safeUrlValidator,
                policyEngine,
                autodiscoveryService,
                healthMonitor,
                seedCatalog,
                properties
        );
    }

    @Test
    @DisplayName("initSeedCatalogue backfills curated publishers when the registry is already populated")
    void shouldBackfillMissingSeedsWhenRegistryAlreadyPopulated() {
        given(publisherRepository.findByCanonicalDomainWithSources(anyString())).willReturn(Optional.empty());

        registryService.initSeedCatalogue();

        verify(publisherRepository, atLeast(10)).save(any(PublisherEntity.class));
    }

    @Test
    @DisplayName("initSeedCatalogue does not duplicate publishers or feeds already present")
    void shouldNotDuplicateExistingSeeds() {
        PublisherEntity existing = new PublisherEntity(
                "BBC News", "bbc.com", "https://www.bbc.com/news",
                "United Kingdom", "GB", "Global", "en",
                PublisherType.BROADCASTER, null, "World, Sport"
        );
        existing.setId(UUID.randomUUID());
        given(publisherRepository.findByCanonicalDomainWithSources(anyString()))
                .willReturn(Optional.of(existing));
        given(sourceRepository.existsByPublisherIdAndSourceUrl(any(), anyString())).willReturn(true);

        registryService.initSeedCatalogue();

        verify(publisherRepository, never()).save(any());
    }

    @Test
    @DisplayName("initSeedCatalogue adds newly curated feeds to an existing publisher without duplicating registered ones")
    void shouldAddMissingFeedsToExistingPublisher() {
        PublisherEntity existing = new PublisherEntity(
                "BBC News", "bbc.com", "https://www.bbc.com/news",
                "United Kingdom", "GB", "Global", "en",
                PublisherType.BROADCASTER, null, "World, Sport"
        );
        existing.setId(UUID.randomUUID());
        given(publisherRepository.findByCanonicalDomainWithSources(anyString()))
                .willReturn(Optional.of(existing));
        given(sourceRepository.existsByPublisherIdAndSourceUrl(any(), anyString())).willReturn(false);

        registryService.initSeedCatalogue();

        verify(publisherRepository, atLeastOnce()).save(existing);
        assertThat(existing.getSources()).isNotEmpty();
        verify(policyEngine, atLeastOnce()).evaluatePolicyForRobots(any(), any(), anyString(), any());
    }

    @Test
    @DisplayName("initSeedCatalogue saves curated seed publishers on empty database")
    void shouldBootstrapSeedsWhenEmpty() {
        given(publisherRepository.findByCanonicalDomainWithSources(anyString())).willReturn(Optional.empty());

        registryService.initSeedCatalogue();

        verify(publisherRepository, atLeast(10)).save(any(PublisherEntity.class));
    }

    @Test
    @DisplayName("initSeedCatalogue runs deterministic policy verification so new feeds become pollable")
    void shouldVerifySeededSourcesWithoutNetworkCalls() {
        given(publisherRepository.findByCanonicalDomainWithSources(anyString())).willReturn(Optional.empty());
        given(policyEngine.evaluatePolicyForRobots(any(), any(), anyString(), any())).willReturn(
                new SourcePolicyEngine.PolicyAssessmentResult(
                        PolicyEligibility.ALLOWED,
                        "ALLOWED",
                        null,
                        false,
                        false,
                        "Official syndication feed permitted for public aggregation.",
                        null
                )
        );

        registryService.initSeedCatalogue();

        verify(policyEngine, atLeastOnce()).evaluatePolicyForRobots(any(), any(), anyString(), any());
        verify(policyEngine, atLeastOnce()).recordPolicyCheck(any(), any(), any());
        verify(policyEngine, never()).assessPolicy(any(), any());
    }

    @Test
    @DisplayName("getPublishers applies pagination and maps entities to DTOs")
    void shouldGetPublishersPaged() {
        PublisherEntity p = new PublisherEntity(
                "NDTV", "ndtv.com", "https://ndtv.com",
                "India", "IN", "South Asia", "en",
                PublisherType.BROADCASTER, null, "News"
        );
        p.setId(UUID.randomUUID());

        given(publisherRepository.findAll(any(Specification.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(p)));

        PagedResponse<PublisherDto> response = registryService.getPublishers(
                "India", "IN", null, null, null, null, true, null, null,
                0, 10, "createdAt", "desc"
        );

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).name()).isEqualTo("NDTV");
        assertThat(response.totalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("disablePublisher deactivates both publisher and its sources")
    void shouldDisablePublisherAndSources() {
        UUID id = UUID.randomUUID();
        PublisherEntity publisher = new PublisherEntity(
                "Retiring Press", "retiringpress.com", "https://retiringpress.com",
                "India", "IN", null, "en",
                PublisherType.DIGITAL_NATIVE, null, null
        );
        publisher.setId(id);
        publisher.setActive(true);

        PublisherSourceEntity source = new PublisherSourceEntity(
                publisher, "Feed", AccessMethod.RSS, "https://retiringpress.com/rss", "General"
        );
        source.setId(UUID.randomUUID());
        source.setActive(true);

        given(publisherRepository.findById(id)).willReturn(Optional.of(publisher));
        given(sourceRepository.findByPublisherId(id)).willReturn(List.of(source));
        given(publisherRepository.save(any(PublisherEntity.class))).willAnswer(inv -> inv.getArgument(0));

        PublisherDto result = registryService.disablePublisher(id);

        assertThat(result.active()).isFalse();
        assertThat(result.eligibilityStatus()).isEqualTo(PolicyEligibility.DISABLED);
        assertThat(source.isActive()).isFalse();
        assertThat(source.getEligibilityStatus()).isEqualTo(PolicyEligibility.DISABLED);
    }

    @Test
    @DisplayName("getSummary returns aggregated counts across status, country, and method")
    void shouldReturnSummaryMetrics() {
        given(publisherRepository.count()).willReturn(25L);
        given(publisherRepository.countByActive(true)).willReturn(22L);
        given(publisherRepository.countByEligibilityStatus(PolicyEligibility.ALLOWED)).willReturn(18L);
        given(publisherRepository.countByEligibilityStatus(PolicyEligibility.RESTRICTED)).willReturn(2L);
        given(publisherRepository.countByEligibilityStatus(PolicyEligibility.UNCERTAIN)).willReturn(5L);

        given(sourceRepository.countByHealthStatus(HealthStatus.HEALTHY)).willReturn(40L);
        given(sourceRepository.countByHealthStatus(HealthStatus.UNAVAILABLE)).willReturn(3L);

        given(publisherRepository.countPublishersByCountry()).willReturn(List.of(
                new Object[]{"India", 15L},
                new Object[]{"United Kingdom", 5L}
        ));
        given(sourceRepository.countSourcesByMethod()).willReturn(List.of(
                new Object[]{AccessMethod.RSS, 45L},
                new Object[]{AccessMethod.ATOM, 8L}
        ));

        PublisherSummaryDto summary = registryService.getSummary();

        assertThat(summary.totalPublishers()).isEqualTo(25);
        assertThat(summary.activePublishers()).isEqualTo(22);
        assertThat(summary.allowedPublishers()).isEqualTo(18);
        assertThat(summary.publishersByCountry().get("India")).isEqualTo(15);
        assertThat(summary.sourcesByMethod().get("rss")).isEqualTo(45);
    }

    @Test
    @DisplayName("Throws ResourceNotFoundException when querying non-existent publisher")
    void shouldThrowNotFoundForMissingPublisher() {
        UUID missingId = UUID.randomUUID();
        given(publisherRepository.findById(missingId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> registryService.getPublisherHealth(missingId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Publisher not found");
    }
}
