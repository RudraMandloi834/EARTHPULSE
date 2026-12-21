package com.earthpulse.api.sports.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.service.CricketMatchReadService;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.discovery.service.PersonalizedDiscoveryService;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.sports.dto.SportsSpotlightFeedResponse;
import com.earthpulse.api.sports.dto.SportsSpotlightItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sports spotlight feed assembly: classification filtering, image resolution,
 * caching, stale handling and graceful degradation.
 */
@ExtendWith(MockitoExtension.class)
class SportsSpotlightFeedServiceTest {

    @Mock private PersonalizedDiscoveryService discoveryService;
    @Mock private ProcessedArticleRepository processedArticleRepository;
    @Mock private CricketMatchReadService matchReadService;

    private SportsSpotlightFeedService service;
    // The service reads the wall clock for freshness checks, so fixtures must be
    // relative to the real current instant rather than a fixed calendar date.
    private final Instant now = Instant.now();

    @BeforeEach
    void setUp() {
        service = new SportsSpotlightFeedService(
                discoveryService, processedArticleRepository, matchReadService,
                new SportsArticleClassifier(), new SportsSpotlightRanker(),
                new ObjectMapper().findAndRegisterModules(), Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("Builds a ranked feed of breaking news, live matches, results and fixtures")
    void buildsRankedFeed() {
        givenDiscovery(article("a1", "Cricket World Cup final postponed by rain", true, "BREAKING", 5));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        assertThat(feed.items()).isNotEmpty();
        assertThat(feed.items().get(0).type()).isEqualTo(SportsSpotlightItem.TYPE_BREAKING_NEWS);
        assertThat(feed.items()).anyMatch(item ->
                SportsSpotlightItem.TYPE_LIVE_MATCH.equals(item.type()));
        assertThat(feed.items()).anyMatch(item ->
                SportsSpotlightItem.TYPE_MATCH_RESULT.equals(item.type()));
        assertThat(feed.items()).anyMatch(item ->
                SportsSpotlightItem.TYPE_UPCOMING_MATCH.equals(item.type()));
        assertThat(feed.meta().verifiedSportsArticlesAvailable()).isEqualTo(1);
        assertThat(feed.meta().matchesIncluded()).isGreaterThan(0);
    }

    @Test
    @DisplayName("Excludes non-sports articles from the feed")
    void excludesNonSportsArticles() {
        givenDiscovery(
                article("a1", "Parliament passes sports funding bill in new stadium city", false, "NORMAL", 2),
                article("a2", "Bollywood actor opens new film studio", false, "NORMAL", 1));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        assertThat(feed.items()).noneMatch(item -> item.news() != null);
        assertThat(feed.meta().newsConsidered()).isZero();
        // The raw candidate count stays visible for transparency.
        assertThat(feed.meta().verifiedSportsArticlesAvailable()).isEqualTo(2);
    }

    @Test
    @DisplayName("Resolves the publisher-supplied feed image and leaves it null when absent")
    void resolvesPublisherImages() {
        UUID articleId = UUID.randomUUID();
        givenDiscovery(article(articleId.toString(), "Tennis star wins grand slam title", false, "NORMAL", 3));
        givenMatches(false);

        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(articleId);
        CollectedArticleEntity collected = new CollectedArticleEntity();
        collected.setRawMetadata("{\"enclosureUrl\":\"https://cdn.example.com/photo.jpg\"}");
        entity.setCollectedArticle(collected);
        when(processedArticleRepository.findWithCollectedByIdIn(anyList())).thenReturn(List.of(entity));

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        SportsSpotlightItem story = feed.items().stream()
                .filter(item -> item.news() != null)
                .findFirst().orElseThrow();
        assertThat(story.news().imageUrl()).isEqualTo("https://cdn.example.com/photo.jpg");
    }

    @Test
    @DisplayName("Leaves the image null when the publisher supplied no feed enclosure")
    void leavesImageNullWhenAbsent() {
        givenDiscovery(article("a-no-image", "Football club signs record striker", false, "NORMAL", 3));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        SportsSpotlightItem story = feed.items().stream()
                .filter(item -> item.news() != null)
                .findFirst().orElseThrow();
        assertThat(story.news().imageUrl()).isNull();
    }

    @Test
    @DisplayName("Caches the assembled feed and serves the cached copy without re-querying")
    void cachesFeed() {
        givenDiscovery(article("a1", "Cricket team announces squad for the Test series", false, "NORMAL", 3));
        givenMatches(false);

        SportsSpotlightFeedResponse first = service.getSpotlightFeed(10);
        SportsSpotlightFeedResponse second = service.getSpotlightFeed(10);

        assertThat(first.cacheState()).isEqualTo("FRESH");
        assertThat(second.cacheState()).isEqualTo("CACHED");
        verify(discoveryService, times(1)).discoverFeed(any());
    }

    @Test
    @DisplayName("Marks a stale live snapshot instead of presenting it as actively updating")
    void marksStaleLiveMatches() {
        givenDiscovery(article("a1", "Cricket World Cup semi-final preview", false, "NORMAL", 2));
        givenMatches(true);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        SportsSpotlightItem live = feed.items().stream()
                .filter(item -> SportsSpotlightItem.TYPE_LIVE_MATCH.equals(item.type()))
                .findFirst().orElseThrow();
        assertThat(live.stale()).isTrue();
        assertThat(live.rankReasons()).contains("STALE_SNAPSHOT");
    }

    @Test
    @DisplayName("Still serves match data when the news discovery is unavailable")
    void degradesGracefullyWhenNewsUnavailable() {
        when(discoveryService.discoverFeed(any())).thenThrow(new IllegalStateException("db unavailable"));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        assertThat(feed.status()).isEqualTo("OK");
        assertThat(feed.items()).anyMatch(item ->
                SportsSpotlightItem.TYPE_LIVE_MATCH.equals(item.type()));
    }

    @Test
    @DisplayName("Demotes breaking-news overflow to trending instead of dropping it")
    void breakingOverflowIsDemotedNotDropped() {
        givenDiscovery(
                article("b1", "Cricket World Cup final postponed after rain in Melbourne", true, "BREAKING", 5),
                article("b2", "India hockey team wins Asia Cup final in penalty shootout", true, "BREAKING", 4),
                article("b3", "Formula 1 Grand Prix qualifying halted by thunderstorm", true, "BREAKING", 3),
                article("b4", "Tennis star withdraws from Wimbledon with shoulder injury", true, "BREAKING", 2),
                article("b5", "NBA playoffs game postponed due to arena power outage", true, "BREAKING", 1));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(20);

        long breaking = feed.items().stream()
                .filter(item -> SportsSpotlightItem.TYPE_BREAKING_NEWS.equals(item.type())).count();
        long trending = feed.items().stream()
                .filter(item -> SportsSpotlightItem.TYPE_TRENDING_STORY.equals(item.type())).count();
        assertThat(breaking).isEqualTo(4);
        assertThat(trending).isEqualTo(1);
        assertThat(feed.items().stream().filter(item -> item.news() != null).count()).isEqualTo(5);
    }

    @Test
    @DisplayName("Never presents an old article as breaking news")
    void oldArticleIsNotBreaking() {
        givenDiscovery(article("a-old", "Cricket World Cup final postponed by rain", true, "BREAKING", 5,
                now.minusSeconds(18 * 3600L), "EXACT"));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        assertThat(feed.items()).noneMatch(item ->
                SportsSpotlightItem.TYPE_BREAKING_NEWS.equals(item.type()));
    }

    @Test
    @DisplayName("Never presents a story with an unverified publication time as breaking")
    void fallbackTimestampIsNotBreaking() {
        givenDiscovery(article("a-fallback", "Cricket World Cup final postponed by rain", true, "BREAKING", 5,
                now.minusSeconds(900), "FALLBACK"));
        givenMatches(false);

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        assertThat(feed.items()).noneMatch(item ->
                SportsSpotlightItem.TYPE_BREAKING_NEWS.equals(item.type()));
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private void givenDiscovery(PersonalizedArticleDto... articles) {
        PersonalizedFeedResponse response = new PersonalizedFeedResponse(
                "OK", "top_stories", "ranked", "48h", false, true,
                0, articles.length, articles.length, 1, true, true, 0,
                List.of(articles), Map.of(), List.of(),
                PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE, now);
        lenient().when(discoveryService.discoverFeed(any())).thenReturn(response);
    }

    private void givenMatches(boolean stale) {
        lenient().when(matchReadService.getLive(any(Integer.class)))
                .thenReturn(new CricketResponse<>(List.of(liveMatch()), status(stale)));
        lenient().when(matchReadService.getMatches(eq(CricketMatchStatus.SCHEDULED), any(Integer.class)))
                .thenReturn(new CricketResponse<>(List.of(upcomingMatch()), status(stale)));
        lenient().when(matchReadService.getMatches(eq(CricketMatchStatus.COMPLETED), any(Integer.class)))
                .thenReturn(new CricketResponse<>(List.of(resultMatch()), status(stale)));
    }

    private CricketDataStatus status(boolean stale) {
        return new CricketDataStatus(false, stale, List.of(), now);
    }

    private PersonalizedArticleDto article(String id, String title, boolean breaking,
                                           String breakingState, int corroboration) {
        return article(id, title, breaking, breakingState, corroboration,
                now.minusSeconds(900), "EXACT");
    }

    private PersonalizedArticleDto article(String id, String title, boolean breaking,
                                           String breakingState, int corroboration,
                                           Instant publishedAt, String publishedAtConfidence) {
        return new PersonalizedArticleDto(
                id,
                title,
                "Verified crawler summary for the article.",
                "https://news.example.com/" + id,
                "news.example.com",
                "Example Sports Desk",
                "earthpulse-rss",
                publishedAt,
                publishedAtConfidence,
                now.minusSeconds(600),
                "Example Sports Desk",
                "en",
                ProcessingCategory.SPORTS.getId(),
                ProcessingCategory.SPORTS.getDisplayName(),
                "IN", "IN", null, null, null, null, "NATIONAL",
                corroboration,
                corroboration >= 3 ? "STRONG" : "DEVELOPING",
                82.0,
                breakingState,
                breaking,
                null, null, null,
                0.7,
                null,
                1,
                List.of("news.example.com"),
                0.6, 0.0, 0.6,
                List.of(), List.of(), List.of(), List.of());
    }

    private CricketMatch liveMatch() {
        return new CricketMatch("m-live", "India vs Australia",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null)),
                null, "World Test Championship", "Wankhede Stadium",
                OffsetDateTime.ofInstant(now.minusSeconds(3600), ZoneOffset.UTC),
                CricketMatchStatus.LIVE, new CricketScore("42.3", 250, 4, null, 250, 240),
                List.of(), true, CricketProvider.BIGBALLS, "LIVE",
                null, null, null, null, null, null, null,
                now.minusSeconds(60), CricketProvider.BIGBALLS, CricketStatusVerification.CONFIRMED);
    }

    @Test
    @DisplayName("Excludes stale or unverified active matches from live spotlight cards")
    void excludesStaleLiveMatches() {
        givenDiscovery(article("a1", "Cricket World Cup semi-final preview", false, "NORMAL", 2));
        CricketMatch staleLive = new CricketMatch("m-stale-live", "Australia vs New Zealand",
                List.of(new TeamRef("Australia", "AUS", null), new TeamRef("New Zealand", "NZ", null)),
                null, "Test Series", "Adelaide Oval",
                OffsetDateTime.parse("2026-12-17T00:30:00Z"),
                CricketMatchStatus.STUMPS, null, List.of(), false,
                CricketProvider.HIGHLIGHTLY, "STUMPS",
                null, null, null, null, null, null, null,
                Instant.parse("2026-12-17T10:00:00Z"), CricketProvider.HIGHLIGHTLY, null);
        lenient().when(matchReadService.getLive(any(Integer.class)))
                .thenReturn(new CricketResponse<>(List.of(staleLive, liveMatch()), status(false)));
        lenient().when(matchReadService.getMatches(eq(CricketMatchStatus.SCHEDULED), any(Integer.class)))
                .thenReturn(new CricketResponse<>(List.of(upcomingMatch()), status(false)));
        lenient().when(matchReadService.getMatches(eq(CricketMatchStatus.COMPLETED), any(Integer.class)))
                .thenReturn(new CricketResponse<>(List.of(resultMatch()), status(false)));

        SportsSpotlightFeedResponse feed = service.getSpotlightFeed(10);

        assertThat(feed.items()).noneMatch(item ->
                item.key() != null && item.key().contains("m-stale-live"));
        assertThat(feed.items()).anyMatch(item ->
                SportsSpotlightItem.TYPE_LIVE_MATCH.equals(item.type())
                        && item.key().contains("m-live"));
    }

    private CricketMatch resultMatch() {
        return new CricketMatch("m-result", "India vs Australia",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null)),
                null, "World Test Championship", "Wankhede Stadium",
                OffsetDateTime.ofInstant(now.minusSeconds(7200), ZoneOffset.UTC),
                CricketMatchStatus.COMPLETED,
                new CricketScore("95.0", 401, 8, "India won by 5 wickets", 401, 350),
                List.of(), true, null, "COMPLETED");
    }

    private CricketMatch upcomingMatch() {
        return new CricketMatch("m-upcoming", "England vs New Zealand",
                List.of(new TeamRef("England", "ENG", null), new TeamRef("New Zealand", "NZ", null)),
                null, "Test Series", "Lord's",
                OffsetDateTime.ofInstant(now.plusSeconds(3600), ZoneOffset.UTC),
                CricketMatchStatus.SCHEDULED, null,
                List.of(), false, null, "SCHEDULED");
    }
}
