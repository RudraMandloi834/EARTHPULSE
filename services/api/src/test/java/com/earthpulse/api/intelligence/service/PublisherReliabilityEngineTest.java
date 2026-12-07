package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.intelligence.dto.PublisherReliabilityDto;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

class PublisherReliabilityEngineTest {

    private PublisherRepository publisherRepository;
    private PublisherReliabilityEngine engine;

    @BeforeEach
    void setUp() {
        publisherRepository = Mockito.mock(PublisherRepository.class);
        engine = new PublisherReliabilityEngine(publisherRepository);
    }

    @Test
    @DisplayName("Unregistered publisher receives neutral baseline score without negative penalties")
    void testUnregisteredPublisherBaseline() {
        given(publisherRepository.findByCanonicalDomain("unknown-news.org")).willReturn(Optional.empty());

        PublisherReliabilityDto dto = engine.evaluateDomainReliability("unknown-news.org");

        assertThat(dto.domain()).isEqualTo("unknown-news.org");
        assertThat(dto.reliabilityScore()).isEqualTo(60.0); // Neutral baseline
        assertThat(dto.confidence()).isEqualTo(ConfidenceLevel.LOW);
        assertThat(dto.missingEvidenceNotes()).isNotEmpty();
        assertThat(dto.missingEvidenceNotes().get(1)).contains("Missing evidence is not treated as negative evidence");
    }

    @Test
    @DisplayName("Verified publisher with healthy feed scores high reliability and high confidence")
    void testVerifiedHealthyPublisher() {
        PublisherEntity pub = new PublisherEntity("The Hindu", "thehindu.com", PublisherType.BROADCASTER);
        pub.setEligibilityStatus(PolicyEligibility.ALLOWED);
        pub.setHealthStatus(HealthStatus.HEALTHY);

        PublisherSourceEntity src1 = new PublisherSourceEntity(pub, "National RSS", AccessMethod.RSS, "https://thehindu.com/rss", "NATIONAL");
        PublisherSourceEntity src2 = new PublisherSourceEntity(pub, "Web Crawler", AccessMethod.PERMITTED_HTML, "https://thehindu.com/news", "GENERAL");
        pub.addSource(src1);
        pub.addSource(src2);

        given(publisherRepository.findByCanonicalDomain("thehindu.com")).willReturn(Optional.of(pub));

        PublisherReliabilityDto dto = engine.evaluatePublisherReliability(pub);

        assertThat(dto.reliabilityScore()).isGreaterThanOrEqualTo(85.0);
        assertThat(dto.confidence()).isEqualTo(ConfidenceLevel.HIGH);
        assertThat(dto.scoreComponents()).containsKeys("provenance", "sourceHealth", "metadataQuality", "reportingIndependence");
        assertThat(dto.scoreComponents().get("provenance")).isEqualTo(30.0);
        assertThat(dto.scoreComponents().get("sourceHealth")).isEqualTo(25.0);
    }

    @Test
    @DisplayName("Disabled publisher reflects provenance score adjustment while preserving transparency")
    void testDisabledPublisher() {
        PublisherEntity pub = new PublisherEntity("Problematic Press", "probpress.com", PublisherType.DIGITAL_NATIVE);
        pub.setEligibilityStatus(PolicyEligibility.DISABLED);
        pub.setHealthStatus(HealthStatus.UNAVAILABLE);

        PublisherReliabilityDto dto = engine.evaluatePublisherReliability(pub);

        assertThat(dto.scoreComponents().get("provenance")).isEqualTo(5.0);
        assertThat(dto.scoreComponents().get("sourceHealth")).isEqualTo(5.0);
        assertThat(dto.reliabilityScore()).isLessThan(50.0);
        assertThat(dto.evidenceSignals()).anyMatch(s -> s.contains("administratively disabled"));
    }
}
