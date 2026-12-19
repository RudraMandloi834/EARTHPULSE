package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.collection.dto.RawFeedItem;
import com.earthpulse.api.collection.service.CollectionRetryPolicy;
import com.earthpulse.api.collection.service.CollectionScheduler;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionSchedulerTest {

    private CollectionProperties properties;
    private CollectionRetryPolicy retryPolicy;
    private CollectionScheduler scheduler;

    @BeforeEach
    void setUp() {
        properties = new CollectionProperties();
        properties.setDefaultRssIntervalMinutes(15);
        properties.setFrequentRssIntervalMinutes(5);
        properties.setSlowRssIntervalMinutes(60);
        properties.setNotModifiedBackoffMultiplier(1.5);

        retryPolicy = new CollectionRetryPolicy();
        scheduler = new CollectionScheduler(properties, retryPolicy);
    }

    private PublisherSourceEntity createTestSource(String category) {
        PublisherSourceEntity source = new PublisherSourceEntity(
                UUID.randomUUID(),
                "https://example.com/rss",
                AccessMethod.RSS
        );
        source.setCategory(category);
        source.setFetchIntervalMinutes(15);
        return source;
    }

    @Test
    @DisplayName("Should reset interval to baseline on HTTP 200 SUCCESS")
    void testSuccessResetsInterval() {
        PublisherSourceEntity source = createTestSource("general");
        source.setFetchIntervalMinutes(45); // previously backed off
        source.setFailureCount(2);

        RawFeedItem item = new RawFeedItem("Title", "https://example.com/1", "Desc", "Author", Instant.now(), null, null, null, null);
        FetchResult result = FetchResult.success(200, "\"etag-123\"", "Wed, 21 Oct 2026 07:28:00 GMT", List.of(item), 150);

        scheduler.updateSchedulingAfterFetch(source, result);

        assertThat(source.getFailureCount()).isEqualTo(0);
        assertThat(source.getHealthStatus()).isEqualTo(HealthStatus.HEALTHY);
        assertThat(source.getCooldownUntil()).isNull();
        assertThat(source.getCurrentEtag()).isEqualTo("\"etag-123\"");
        assertThat(source.getCurrentLastModified()).isEqualTo("Wed, 21 Oct 2026 07:28:00 GMT");
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(15);
        assertThat(source.getNextFetchAt()).isAfter(Instant.now().plusSeconds(14 * 60));
    }

    @Test
    @DisplayName("Should use shorter frequent interval for breaking news sources")
    void testBreakingNewsBaselineInterval() {
        PublisherSourceEntity source = createTestSource("breaking news");
        FetchResult result = FetchResult.success(200, null, null, List.of(), 100);

        scheduler.updateSchedulingAfterFetch(source, result);

        assertThat(source.getFetchIntervalMinutes()).isEqualTo(5);
    }

    @Test
    @DisplayName("Should poll sports section feeds on the frequent baseline interval")
    void testSportsBaselineInterval() {
        PublisherSourceEntity source = createTestSource("Sports");
        FetchResult result = FetchResult.success(200, null, null, List.of(), 100);

        scheduler.updateSchedulingAfterFetch(source, result);

        assertThat(source.getFetchIntervalMinutes()).isEqualTo(5);
    }

    @Test
    @DisplayName("Should progressively expand interval on HTTP 304 NOT_MODIFIED")
    void testNotModifiedExpandsInterval() {
        PublisherSourceEntity source = createTestSource("general");
        source.setFetchIntervalMinutes(15);

        FetchResult result = FetchResult.notModified("\"etag-123\"", null, 80);
        scheduler.updateSchedulingAfterFetch(source, result);

        // 15 * 1.5 = 22
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(22);

        // Second 304: 22 * 1.5 = 33
        scheduler.updateSchedulingAfterFetch(source, result);
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(33);

        // Cap at slow interval (60 minutes)
        source.setFetchIntervalMinutes(50);
        scheduler.updateSchedulingAfterFetch(source, result);
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(60);
    }

    @Test
    @DisplayName("Should put source into COOLDOWN on HTTP 429 RATE_LIMITED")
    void testRateLimitedEntersCooldown() {
        PublisherSourceEntity source = createTestSource("general");
        FetchResult result = FetchResult.rateLimited(429, 90L, 50, "Rate limited");

        scheduler.updateSchedulingAfterFetch(source, result);

        assertThat(source.getFailureCount()).isEqualTo(1);
        assertThat(source.getHealthStatus()).isEqualTo(HealthStatus.COOLDOWN);
        assertThat(source.getCooldownUntil()).isNotNull();
        assertThat(source.getNextFetchAt()).isEqualTo(source.getCooldownUntil());
    }

    @Test
    @DisplayName("Should mark source RESTRICTED on HTTP 403 Forbidden")
    void testForbiddenMarksRestricted() {
        PublisherSourceEntity source = createTestSource("general");
        FetchResult result = FetchResult.failure(FetchResult.FetchStatus.FORBIDDEN, 403, 100, "Forbidden");

        scheduler.updateSchedulingAfterFetch(source, result);

        assertThat(source.getEligibilityStatus()).isEqualTo(PolicyEligibility.RESTRICTED);
        assertThat(source.getHealthStatus()).isEqualTo(HealthStatus.POLICY_RESTRICTED);
    }

    @Test
    @DisplayName("Should mark DEGRADED then UNAVAILABLE on repeated server errors")
    void testRepeatedServerErrorsDegradeHealth() {
        PublisherSourceEntity source = createTestSource("general");
        FetchResult result = FetchResult.failure(FetchResult.FetchStatus.SERVER_ERROR, 500, 100, "Internal Server Error");

        scheduler.updateSchedulingAfterFetch(source, result);
        assertThat(source.getHealthStatus()).isEqualTo(HealthStatus.DEGRADED);
        assertThat(source.getFailureCount()).isEqualTo(1);

        scheduler.updateSchedulingAfterFetch(source, result);
        assertThat(source.getHealthStatus()).isEqualTo(HealthStatus.DEGRADED);
        assertThat(source.getFailureCount()).isEqualTo(2);

        scheduler.updateSchedulingAfterFetch(source, result);
        assertThat(source.getHealthStatus()).isEqualTo(HealthStatus.UNAVAILABLE);
        assertThat(source.getFailureCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("Should promote trusted active feeds delivering new articles to 5-minute polling")
    void testAdaptivePromotionForFrequentNewArticles() {
        PublisherSourceEntity source = createTestSource("National");
        com.earthpulse.api.publisher.entity.PublisherEntity pub =
                new com.earthpulse.api.publisher.entity.PublisherEntity("The Hindu", "thehindu.com", com.earthpulse.api.publisher.model.PublisherType.NATIONAL_NEWSPAPER);
        pub.setTrustScore(0.92);
        source.setPublisher(pub);

        RawFeedItem item = new RawFeedItem("Breaking headline", "https://thehindu.com/1", "Desc", "Staff", Instant.now(), null, null, null, null);
        FetchResult result = FetchResult.success(200, null, null, List.of(item), 120);

        scheduler.updateSchedulingAfterFetch(source, result, 3);
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(5);
    }

    @Test
    @DisplayName("Should back off gradually on consecutive HTTP 200 zero-new responses and snap back when articles arrive")
    void testZeroNewBackoffAndSnapBack() {
        PublisherSourceEntity source = createTestSource("National");
        com.earthpulse.api.publisher.entity.PublisherEntity pub =
                new com.earthpulse.api.publisher.entity.PublisherEntity("Example", "example.com", com.earthpulse.api.publisher.model.PublisherType.NATIONAL_NEWSPAPER);
        pub.setTrustScore(0.85);
        source.setPublisher(pub);

        RawFeedItem item = new RawFeedItem("Headline", "https://example.com/1", "Desc", "Staff", Instant.now(), null, null, null, null);
        FetchResult unchanged = FetchResult.success(200, null, null, List.of(item), 100);

        // 1st zero-new cycle: steps to default 15 min
        scheduler.updateSchedulingAfterFetch(source, unchanged, 0);
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(15);

        // 2nd consecutive zero-new cycle: expands by 1.5x -> 22 min
        scheduler.updateSchedulingAfterFetch(source, unchanged, 0);
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(22);

        // New articles arrive: immediately snaps back to 5 min
        scheduler.updateSchedulingAfterFetch(source, unchanged, 2);
        assertThat(source.getFetchIntervalMinutes()).isEqualTo(5);
    }

    @Test
    @DisplayName("Should enforce crawlDelay and PERMITTED_HTML minimum interval floors")
    void testCrawlDelayAndHtmlFloorsRespected() {
        PublisherSourceEntity htmlSource = new PublisherSourceEntity(
                UUID.randomUUID(), "https://example.com/news", AccessMethod.PERMITTED_HTML
        );
        htmlSource.setCategory("Top Stories");
        RawFeedItem item = new RawFeedItem("Story", "https://example.com/news/1", "Desc", "Staff", Instant.now(), null, null, null, null);
        FetchResult result = FetchResult.success(200, null, null, List.of(item), 200);

        scheduler.updateSchedulingAfterFetch(htmlSource, result, 5);
        assertThat(htmlSource.getFetchIntervalMinutes()).isGreaterThanOrEqualTo(30);

        PublisherSourceEntity delayedRss = createTestSource("Top Stories");
        delayedRss.setMetadata("{\"crawlDelaySeconds\": 1200}");
        scheduler.updateSchedulingAfterFetch(delayedRss, result, 4);
        assertThat(delayedRss.getFetchIntervalMinutes()).isGreaterThanOrEqualTo(20);
    }
}
