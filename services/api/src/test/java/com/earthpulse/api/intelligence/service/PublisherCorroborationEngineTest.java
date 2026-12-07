package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.intelligence.dto.EventCorroborationDto;
import com.earthpulse.api.intelligence.model.CorroborationStrength;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

class PublisherCorroborationEngineTest {

    private PublisherRepository publisherRepository;
    private PublisherReliabilityEngine reliabilityEngine;
    private PublisherCorroborationEngine corroborationEngine;

    @BeforeEach
    void setUp() {
        publisherRepository = Mockito.mock(PublisherRepository.class);
        reliabilityEngine = new PublisherReliabilityEngine(publisherRepository);
        corroborationEngine = new PublisherCorroborationEngine(publisherRepository, reliabilityEngine);
    }

    private NewsArticleDto createArticle(String id, String title, String domain, String country, Instant pubAt) {
        return new NewsArticleDto(
                id,
                title,
                "https://" + domain + "/news/" + id,
                null,
                domain,
                pubAt.toString(),
                pubAt,
                null,
                "en",
                country,
                "DISASTER",
                19.076,
                72.8777,
                "Mumbai",
                null,
                "HIGH",
                "Direct report",
                null,
                null,
                "crawler"
        );
    }

    private EventEntity createPhysicalEvent() {
        EventEntity ev = new EventEntity();
        ev.setId("test-event-1");
        ev.setTitle("Cyclone Warning Mumbai Coast");
        ev.setCategory(EventCategory.WEATHER);
        ev.setSeverity(EventSeverity.HIGH);
        ev.setVeracity(VeracityTier.CONFIRMED);
        ev.setSourceName("IMD");
        ev.setEventTime(Instant.now());
        ev.setLatitude(18.922);
        ev.setLongitude(72.834);
        return ev;
    }

    @Test
    @DisplayName("Empty articles list evaluates accurately with physical sensor anchor")
    void testEmptyArticlesWithSensor() {
        EventEntity ev = createPhysicalEvent();
        EventCorroborationDto dto = corroborationEngine.evaluateCorroboration("cluster-1", ev, Collections.emptyList(), Collections.emptyList());

        assertThat(dto.independentPublisherCount()).isEqualTo(0);
        assertThat(dto.totalArticleCount()).isEqualTo(0);
        assertThat(dto.corroborationStrength()).isEqualTo(CorroborationStrength.SINGLE_SOURCE);
        assertThat(dto.summaryRationale()).contains("physical sensor telemetry");
    }

    @Test
    @DisplayName("Multiple articles from the same domain are counted as a single independent publisher")
    void testSamePublisherMultipleArticles() {
        Instant now = Instant.now();
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Mumbai Heavy Rain Alert", "thehindu.com", "IN", now.minusSeconds(3600)),
                createArticle("2", "Mumbai Waterlogging Update", "thehindu.com", "IN", now.minusSeconds(1800)),
                createArticle("3", "Mumbai Transport Stalled", "thehindu.com", "IN", now)
        );

        EventCorroborationDto dto = corroborationEngine.evaluateCorroboration("cluster-1", null, Collections.emptyList(), articles);

        assertThat(dto.totalArticleCount()).isEqualTo(3);
        assertThat(dto.independentPublisherCount()).isEqualTo(1);
        assertThat(dto.corroborationStrength()).isEqualTo(CorroborationStrength.SINGLE_SOURCE);
        assertThat(dto.independentPublishers()).hasSize(1);
        assertThat(dto.independentPublishers().get(0).articleCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("Syndicated wire copies are identified and counted as exactly one independent source")
    void testSyndicatedWireCopiesDeduplicated() {
        Instant now = Instant.now();
        List<NewsArticleDto> articles = List.of(
                // 3 syndicated copies from PTI
                createArticle("1", "Cyclone Approaches Gujarat Coast: PTI", "pti.in", "IN", now.minusSeconds(3600)),
                createArticle("2", "Cyclone Approaches Gujarat Coast - PTI", "ndtv.com", "IN", now.minusSeconds(3500)),
                createArticle("3", "Cyclone Approaches Gujarat Coast (PTI)", "indianexpress.com", "IN", now.minusSeconds(3400)),
                // 1 genuinely independent original report
                createArticle("4", "Local Fishermen Warned of High Waves", "thehindu.com", "IN", now)
        );

        EventCorroborationDto dto = corroborationEngine.evaluateCorroboration("cluster-1", null, Collections.emptyList(), articles);

        assertThat(dto.totalArticleCount()).isEqualTo(4);
        assertThat(dto.syndicatedArticleCount()).isEqualTo(3);
        // PTI wire group (1) + thehindu.com independent (1) = 2 independent publishers
        assertThat(dto.independentPublisherCount()).isEqualTo(2);
        assertThat(dto.corroborationStrength()).isEqualTo(CorroborationStrength.DEVELOPING);
        assertThat(dto.syndicatedWireGroups()).hasSize(1);
        assertThat(dto.syndicatedWireGroups().get(0).syndicatedCopyCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("Cross-national reporting evaluates high source diversity")
    void testSourceDiversityAcrossCountries() {
        Instant now = Instant.now();
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Earthquake strikes off coast", "thehindu.com", "IN", now),
                createArticle("2", "Seismic tremors recorded", "japantimes.co.jp", "JP", now),
                createArticle("3", "Pacific tsunami warning system active", "reuters.com", "US", now),
                createArticle("4", "International seismology network alerts", "bbc.com", "GB", now)
        );

        EventCorroborationDto dto = corroborationEngine.evaluateCorroboration("cluster-1", null, Collections.emptyList(), articles);

        assertThat(dto.independentPublisherCount()).isEqualTo(4);
        assertThat(dto.corroborationStrength()).isEqualTo(CorroborationStrength.MODERATE);
        assertThat(dto.distinctCountriesCount()).isGreaterThanOrEqualTo(3);
        assertThat(dto.sourceDiversity().isMultiNational()).isTrue();
        assertThat(dto.sourceDiversity().diversityScore()).isGreaterThanOrEqualTo(0.8);
    }
}
