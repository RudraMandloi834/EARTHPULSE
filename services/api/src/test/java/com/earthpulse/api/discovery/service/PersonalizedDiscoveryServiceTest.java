package com.earthpulse.api.discovery.service;

import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.discovery.dto.RelevanceReasonDto;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.GeographicRelevanceEngine;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PersonalizedDiscoveryServiceTest {

    private ProcessedArticleRepository processedArticleRepository;
    private PersonalizedDiscoveryService discoveryService;

    @BeforeEach
    void setUp() {
        processedArticleRepository = Mockito.mock(ProcessedArticleRepository.class);
        CountryRegistry countryRegistry = new CountryRegistry();
        GeographicKnowledgeRegistry knowledgeRegistry = new GeographicKnowledgeRegistry();
        PersonalizedPreferenceValidator validator = new PersonalizedPreferenceValidator(countryRegistry);
        PersonalizedRelevanceEngine engine = new PersonalizedRelevanceEngine(
                countryRegistry, knowledgeRegistry, new GeographicRelevanceEngine(), validator
        );
        discoveryService = new PersonalizedDiscoveryService(
                processedArticleRepository, null, null, null, null,
                validator, engine, countryRegistry, null
        );
    }

    private ProcessedArticleEntity entity(
            String title,
            String url,
            String category,
            String countryCode,
            String city,
            Instant publishedAt
    ) {
        ProcessedArticleEntity pa = new ProcessedArticleEntity();
        pa.setId(UUID.randomUUID());
        pa.setCollectedArticleId(UUID.randomUUID());
        pa.setPublisherId(UUID.randomUUID());
        pa.setSourceId(UUID.randomUUID());
        pa.setTitle(title);
        pa.setSummary(title);
        pa.setCanonicalUrl(url);
        pa.setPrimaryCategory(category);
        pa.setCountryCode(countryCode);
        pa.setCountry(countryCode);
        pa.setCity(city);
        pa.setGeographicScope(city != null ? "LOCAL" : "NATIONAL");
        pa.setNormalizedPublishedAt(publishedAt);
        pa.setSyndicatedSourceCount(1);
        return pa;
    }

    @Test
    @DisplayName("Cache isolation: neutral candidate pool never leaks User A preferences or ranking into User B or unpersonalized requests")
    void shouldIsolatePersonalizedResponsesAcrossUsersAndNeutralCache() {
        Instant now = Instant.now();
        ProcessedArticleEntity techJapan = entity(
                "Tokyo semiconductor AI chip plant begins testing",
                "https://jp.example/ai",
                "TECHNOLOGY_AI",
                "JP",
                "Tokyo",
                now.minus(2, ChronoUnit.HOURS)
        );
        ProcessedArticleEntity healthIndia = entity(
                "Delhi public hospital expands vaccine research initiative",
                "https://in.example/health",
                "HEALTH",
                "IN",
                "New Delhi",
                now.minus(1, ChronoUnit.HOURS)
        );

        when(processedArticleRepository.findRecentWithPublisher(any(Pageable.class)))
                .thenReturn(List.of(techJapan, healthIndia));

        // Request 1: User A prefers TECH + JP
        PersonalizedDiscoveryRequest userA = new PersonalizedDiscoveryRequest(
                List.of("TECH"), null, List.of("JP"), null, List.of("Tokyo"),
                null, null, null, null, null, "all", null, null, null,
                "ranked", "top_stories", true, true, null, null, 0, 20
        );
        PersonalizedFeedResponse respA = discoveryService.discoverFeed(userA);

        assertThat(respA.personalizationApplied()).isTrue();
        assertThat(respA.items().get(0).canonicalUrl()).isEqualTo("https://jp.example/ai");
        assertThat(respA.items().get(0).personalizationBoost()).isGreaterThan(0.0);

        // Cache should store strictly 1 neutral key with ZERO user preferences embedded
        assertThat(discoveryService.getNeutralCacheSize()).isEqualTo(1);
        assertThat(discoveryService.getNeutralCacheKeys())
                .allMatch(k -> !k.contains("TECH") && !k.contains("JP") && !k.contains("Tokyo"));

        // Request 2: User B prefers HEALTH + IN (uses cached neutral candidates!)
        PersonalizedDiscoveryRequest userB = new PersonalizedDiscoveryRequest(
                List.of("HEALTH"), null, List.of("IN"), null, List.of("New Delhi"),
                null, null, null, null, null, "all", null, null, null,
                "ranked", "top_stories", true, true, null, null, 0, 20
        );
        PersonalizedFeedResponse respB = discoveryService.discoverFeed(userB);

        // Repository was only queried ONCE (neutral candidate cache hit), yet User B gets HEALTH+IN first!
        verify(processedArticleRepository, times(1)).findRecentWithPublisher(any(Pageable.class));
        assertThat(respB.items().get(0).canonicalUrl()).isEqualTo("https://in.example/health");
        assertThat(respB.items().get(0).matchedInterests()).containsExactly("HEALTH");
        assertThat(respB.items().get(0).relevanceReasons())
                .noneMatch(r -> r.label().contains("Tokyo") || r.label().contains("Technology"));

        // Request 3: Unpersonalized request immediately after A & B must have zero boost and zero personalization reasons
        PersonalizedDiscoveryRequest unpersonalized = new PersonalizedDiscoveryRequest(
                List.of("TECH"), null, List.of("JP"), null, null,
                null, null, null, null, null, "all", null, null, null,
                "ranked", "top_stories", false, true, null, null, 0, 20
        );
        PersonalizedFeedResponse respUnpers = discoveryService.discoverFeed(unpersonalized);
        assertThat(respUnpers.personalizationApplied()).isFalse();
        assertThat(respUnpers.items())
                .allMatch(item -> item.personalizationBoost() == 0.0)
                .allMatch(item -> item.relevanceReasons().stream()
                        .noneMatch(r -> RelevanceReasonDto.TYPE_PERSONALIZATION.equals(r.signalType())));
    }

    @Test
    @DisplayName("Rejects Null Island (0,0) coordinates with warning and supports pagination")
    void shouldWarnOnNullIslandAndPaginateCorrectly() {
        Instant now = Instant.now();
        ProcessedArticleEntity a1 = entity("Story 1 economics trade", "https://ex.com/1", "BUSINESS_ECONOMY", "IN", null, now.minus(1, ChronoUnit.HOURS));
        ProcessedArticleEntity a2 = entity("Story 2 climate emissions", "https://ex.com/2", "ENVIRONMENT_CLIMATE", "IN", null, now.minus(2, ChronoUnit.HOURS));
        ProcessedArticleEntity a3 = entity("Story 3 space rocket launch", "https://ex.com/3", "SCIENCE_SPACE", "US", null, now.minus(3, ChronoUnit.HOURS));

        when(processedArticleRepository.findRecentWithPublisher(any(Pageable.class)))
                .thenReturn(List.of(a1, a2, a3));

        PersonalizedDiscoveryRequest page0Req = new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                null, null, null, null, null, "all", null, null, null,
                "latest", "latest", true, true, 0.0, 0.0, 0, 2
        );
        PersonalizedFeedResponse page0 = discoveryService.discoverFeed(page0Req);

        assertThat(page0.status()).isEqualTo("OK");
        assertThat(page0.validationWarnings()).anyMatch(w -> w.contains("Null Island"));
        assertThat(page0.totalElements()).isEqualTo(3);
        assertThat(page0.totalPages()).isEqualTo(2);
        assertThat(page0.items()).hasSize(2);
        assertThat(page0.isFirst()).isTrue();
        assertThat(page0.isLast()).isFalse();

        PersonalizedDiscoveryRequest page1Req = new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                null, null, null, null, null, "all", null, null, null,
                "latest", "latest", true, true, null, null, 1, 2
        );
        PersonalizedFeedResponse page1 = discoveryService.discoverFeed(page1Req);
        assertThat(page1.items()).hasSize(1);
        assertThat(page1.isFirst()).isFalse();
        assertThat(page1.isLast()).isTrue();
    }

    @Test
    @DisplayName("Filtered queries push down via Specification and keep cache keys isolated across country, category, timeRange, and sort")
    @SuppressWarnings("unchecked")
    void shouldIsolateNeutralCacheKeysAcrossFilterDimensionsAndPushDownFilters() {
        Instant now = Instant.now();
        ProcessedArticleEntity inTech = entity(
                "Bengaluru AI semiconductor fab online",
                "https://in.example/tech",
                "TECHNOLOGY_AI",
                "IN",
                "Bengaluru",
                now.minus(2, ChronoUnit.HOURS)
        );
        ProcessedArticleEntity gbPolitics = entity(
                "London parliament debates energy bill",
                "https://gb.example/politics",
                "POLITICS_GOVERNMENT",
                "GB",
                "London",
                now.minus(3, ChronoUnit.HOURS)
        );
        ProcessedArticleEntity usRecent = entity(
                "Austin grid storage project approved",
                "https://us.example/grid",
                "ENERGY_INFRASTRUCTURE",
                "US",
                "Austin",
                now.minus(30, ChronoUnit.MINUTES)
        );

        when(processedArticleRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(inTech)))
                .thenReturn(new PageImpl<>(List.of(gbPolitics)))
                .thenReturn(new PageImpl<>(List.of(usRecent)))
                .thenReturn(new PageImpl<>(List.of(usRecent)));

        PersonalizedFeedResponse inTechResp = discoveryService.discoverFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "IN", null, null, "TECHNOLOGY_AI", null, "24h", null, null, null,
                "ranked", "topics", false, false, null, null, 0, 20
        ));
        assertThat(inTechResp.items()).extracting(i -> i.canonicalUrl()).containsExactly("https://in.example/tech");

        PersonalizedFeedResponse gbPolResp = discoveryService.discoverFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "GB", null, null, "POLITICS_GOVERNMENT", null, "7d", null, null, null,
                "ranked", "topics", false, false, null, null, 0, 20
        ));
        assertThat(gbPolResp.items()).extracting(i -> i.canonicalUrl()).containsExactly("https://gb.example/politics");

        PersonalizedFeedResponse us1hResp = discoveryService.discoverFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "US", null, null, null, null, "1h", null, null, null,
                "ranked", "geographic", false, false, null, null, 0, 20
        ));
        assertThat(us1hResp.items()).extracting(i -> i.canonicalUrl()).containsExactly("https://us.example/grid");

        PersonalizedFeedResponse us1hLatestResp = discoveryService.discoverFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "US", null, null, null, null, "1h", null, null, null,
                "latest", "latest", false, false, null, null, 0, 20
        ));
        assertThat(us1hLatestResp.items()).extracting(i -> i.canonicalUrl()).containsExactly("https://us.example/grid");

        // All four filter combinations must occupy distinct cache keys rather than colliding on previous filters
        assertThat(discoveryService.getNeutralCacheSize()).isEqualTo(4);
        assertThat(discoveryService.getNeutralCacheKeys())
                .anySatisfy(k -> assertThat(k).contains("IN").contains("TECHNOLOGY_AI").contains("24h"))
                .anySatisfy(k -> assertThat(k).contains("GB").contains("POLITICS_GOVERNMENT").contains("7d"))
                .anySatisfy(k -> assertThat(k).contains("US").contains("1h").contains("ranked"))
                .anySatisfy(k -> assertThat(k).contains("US").contains("1h").contains("latest"));

        verify(processedArticleRepository, times(4)).findAll(any(Specification.class), any(Pageable.class));
    }
}
