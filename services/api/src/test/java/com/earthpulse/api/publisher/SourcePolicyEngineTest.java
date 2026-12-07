package com.earthpulse.api.publisher;

import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherPolicyCheckEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.repository.PublisherPolicyCheckRepository;
import com.earthpulse.api.publisher.service.RobotsPolicyParser;
import com.earthpulse.api.publisher.service.SafeUrlValidator;
import com.earthpulse.api.publisher.service.SourcePolicyEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class SourcePolicyEngineTest {

    @Mock
    private PublisherPolicyCheckRepository policyCheckRepository;

    private SourcePolicyEngine policyEngine;

    @BeforeEach
    void setUp() {
        PublisherRegistryProperties props = new PublisherRegistryProperties();
        SafeUrlValidator validator = new SafeUrlValidator();
        RobotsPolicyParser robotsParser = new RobotsPolicyParser();
        policyEngine = new SourcePolicyEngine(props, validator, robotsParser, policyCheckRepository);
    }

    @Test
    @DisplayName("Classifies upstream 429 and 503 as TEMPORARILY_UNAVAILABLE")
    void shouldHandleRateLimitAndServiceUnavailable() {
        PublisherEntity publisher = new PublisherEntity("BBC", "bbc.co.uk", "https://bbc.co.uk", "United Kingdom", "GB", "Europe", "en", PublisherType.BROADCASTER, null, null);

        SourcePolicyEngine.PolicyAssessmentResult res429 = policyEngine.evaluatePolicyForRobots(publisher, null, "", 429);
        assertThat(res429.eligibility()).isEqualTo(PolicyEligibility.TEMPORARILY_UNAVAILABLE);
        assertThat(res429.robotsStatus()).isEqualTo("HTTP_429");

        SourcePolicyEngine.PolicyAssessmentResult res503 = policyEngine.evaluatePolicyForRobots(publisher, null, "", 503);
        assertThat(res503.eligibility()).isEqualTo(PolicyEligibility.TEMPORARILY_UNAVAILABLE);
        assertThat(res503.robotsStatus()).isEqualTo("HTTP_503");
    }

    @Test
    @DisplayName("Classifies upstream 403 as RESTRICTED")
    void shouldHandleForbidden() {
        PublisherEntity publisher = new PublisherEntity("Restricted Post", "blocked.com", "https://blocked.com", "International", "GLOBAL", null, "en", PublisherType.DIGITAL_NATIVE, null, null);

        SourcePolicyEngine.PolicyAssessmentResult res403 = policyEngine.evaluatePolicyForRobots(publisher, null, "", 403);
        assertThat(res403.eligibility()).isEqualTo(PolicyEligibility.RESTRICTED);
        assertThat(res403.robotsStatus()).isEqualTo("HTTP_FORBIDDEN");
        assertThat(res403.antiAutomationDetected()).isTrue();
    }

    @Test
    @DisplayName("Allows known open syndication domain when robots permits")
    void shouldAllowKnownOpenSyndicationDomain() {
        PublisherEntity publisher = new PublisherEntity("The Hindu", "thehindu.com", "https://www.thehindu.com", "India", "IN", "South Asia", "en", PublisherType.NATIONAL_NEWSPAPER, null, null);
        PublisherSourceEntity source = new PublisherSourceEntity(publisher, "The Hindu National", AccessMethod.RSS, "https://www.thehindu.com/news/national/feeder/default.rss", "National");

        String robots = """
                User-agent: *
                Disallow: /search/
                """;

        SourcePolicyEngine.PolicyAssessmentResult res = policyEngine.evaluatePolicyForRobots(publisher, source, robots, 200);
        assertThat(res.eligibility()).isEqualTo(PolicyEligibility.ALLOWED);
        assertThat(res.robotsStatus()).isEqualTo("ALLOWED");
    }

    @Test
    @DisplayName("Marks unknown domain syndication as UNCERTAIN pending license verification")
    void shouldMarkUnknownSyndicationAsUncertain() {
        PublisherEntity publisher = new PublisherEntity("Unknown Gazette", "unknowngazette123.org", "https://unknowngazette123.org", "United States", "US", "North America", "en", PublisherType.LOCAL_NEWS, null, null);
        PublisherSourceEntity source = new PublisherSourceEntity(publisher, "Gazette Feed", AccessMethod.RSS, "https://unknowngazette123.org/feed.xml", "Local");

        SourcePolicyEngine.PolicyAssessmentResult res = policyEngine.evaluatePolicyForRobots(publisher, source, "", 200);
        assertThat(res.eligibility()).isEqualTo(PolicyEligibility.UNCERTAIN);
        assertThat(res.policyRationale()).contains("commercial terms remain unverified");
    }

    @Test
    @DisplayName("Disallowed feed path in robots.txt results in RESTRICTED")
    void shouldRestrictDisallowedPath() {
        PublisherEntity publisher = new PublisherEntity("Private News", "privatenews.com", "https://privatenews.com", "India", "IN", "South Asia", "en", PublisherType.DIGITAL_NATIVE, null, null);
        PublisherSourceEntity source = new PublisherSourceEntity(publisher, "Hidden Feed", AccessMethod.RSS, "https://privatenews.com/private/feed.xml", "General");

        String robots = """
                User-agent: *
                Disallow: /private/
                """;

        SourcePolicyEngine.PolicyAssessmentResult res = policyEngine.evaluatePolicyForRobots(publisher, source, robots, 200);
        assertThat(res.eligibility()).isEqualTo(PolicyEligibility.RESTRICTED);
        assertThat(res.robotsStatus()).isEqualTo("DISALLOWED_PATH");
    }

    @Test
    @DisplayName("recordPolicyCheck persists audit log and updates entity states")
    void shouldRecordPolicyCheckAndPersist() {
        PublisherEntity publisher = new PublisherEntity("DW", "dw.com", "https://dw.com", "Germany", "DE", "Europe", "en", PublisherType.BROADCASTER, null, null);
        publisher.setId(UUID.randomUUID());

        PublisherSourceEntity source = new PublisherSourceEntity(publisher, "DW Top Stories", AccessMethod.RSS, "https://rss.dw.com/rdf/rss-en-all", "Top Stories");
        source.setId(UUID.randomUUID());

        SourcePolicyEngine.PolicyAssessmentResult assessment = new SourcePolicyEngine.PolicyAssessmentResult(
                PolicyEligibility.ALLOWED,
                "ALLOWED",
                "/search/",
                false,
                false,
                "Permitted syndication",
                null
        );

        given(policyCheckRepository.save(any(PublisherPolicyCheckEntity.class))).willAnswer(inv -> inv.getArgument(0));

        PublisherPolicyCheckEntity saved = policyEngine.recordPolicyCheck(publisher, source, assessment);

        assertThat(saved).isNotNull();
        assertThat(saved.getEligibilityStatus()).isEqualTo(PolicyEligibility.ALLOWED);
        assertThat(publisher.getEligibilityStatus()).isEqualTo(PolicyEligibility.ALLOWED);
        assertThat(source.getEligibilityStatus()).isEqualTo(PolicyEligibility.ALLOWED);

        ArgumentCaptor<PublisherPolicyCheckEntity> captor = ArgumentCaptor.forClass(PublisherPolicyCheckEntity.class);
        verify(policyCheckRepository).save(captor.capture());
        assertThat(captor.getValue().getPublisherId()).isEqualTo(publisher.getId());
    }

    @Test
    @DisplayName("Allows verified official syndication domains while strictly excluding restricted domains like Reuters")
    void shouldAllowVerifiedFeedsAndNeverPermitRestrictedDomains() {
        PublisherEntity iePub = new PublisherEntity("The Indian Express", "indianexpress.com", "https://indianexpress.com", "India", "IN", "National", "en", PublisherType.NATIONAL_NEWSPAPER, null, null);
        PublisherSourceEntity ieSrc = new PublisherSourceEntity(iePub, "IE India", AccessMethod.RSS, "https://indianexpress.com/section/india/feed/", "National");
        SourcePolicyEngine.PolicyAssessmentResult ieRes = policyEngine.evaluatePolicyForRobots(iePub, ieSrc, "User-agent: *\nDisallow: /wp-admin/", 200);
        assertThat(ieRes.eligibility()).isEqualTo(PolicyEligibility.ALLOWED);

        PublisherEntity bbcPub = new PublisherEntity("BBC News", "bbc.com", "https://www.bbc.com/news", "United Kingdom", "GB", "Global", "en", PublisherType.BROADCASTER, null, null);
        PublisherSourceEntity bbcSrc = new PublisherSourceEntity(bbcPub, "BBC World", AccessMethod.RSS, "https://feeds.bbci.co.uk/news/world/rss.xml", "World");
        SourcePolicyEngine.PolicyAssessmentResult bbcRes = policyEngine.evaluatePolicyForRobots(bbcPub, bbcSrc, "User-agent: *\nDisallow: /search", 200);
        assertThat(bbcRes.eligibility()).isEqualTo(PolicyEligibility.ALLOWED);

        PublisherEntity reutersPub = new PublisherEntity("Reuters", "reuters.com", "https://www.reuters.com", "United Kingdom", "GB", "Global", "en", PublisherType.BROADCASTER, null, null);
        PublisherSourceEntity reutersSrc = new PublisherSourceEntity(reutersPub, "Reuters Feed", AccessMethod.RSS, "https://www.reuters.com/rss", "World");
        SourcePolicyEngine.PolicyAssessmentResult reutersRes = policyEngine.evaluatePolicyForRobots(reutersPub, reutersSrc, "", 200);
        assertThat(reutersRes.eligibility()).isEqualTo(PolicyEligibility.UNCERTAIN);
    }
}
