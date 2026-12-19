package com.earthpulse.api.sports.service;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.sports.dto.SportsNewsCard;
import com.earthpulse.api.sports.dto.SportsSpotlightItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ranking, interleaving and honesty rules of the unified sports feed.
 */
class SportsSpotlightRankerTest {

    private final SportsSpotlightRanker ranker = new SportsSpotlightRanker();
    private final Instant now = Instant.parse("2026-12-18T12:00:00Z");

    @Test
    @DisplayName("Ranks major breaking news above live matches, results and trending stories")
    void breakingNewsLeads() {
        SportsNewsCard breaking = breakingCard("news-1", "Cricket World Cup final postponed after rain", 6);
        SportsNewsCard trending = trendingCard("news-2", "Tennis star announces new coach", 2);

        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(breaking), List.of(trending),
                List.of(liveMatch("m-live", 2)), List.of(upcomingMatch("m-up", 26)),
                List.of(resultMatch("m-res", 6)), false, now, 10));

        assertThat(ranked).isNotEmpty();
        assertThat(ranked.get(0).type()).isEqualTo(SportsSpotlightItem.TYPE_BREAKING_NEWS);
        assertThat(ranked.get(0).rankReasons()).contains("BREAKING");
        assertThat(indexOfType(ranked, SportsSpotlightItem.TYPE_LIVE_MATCH))
                .isLessThan(indexOfType(ranked, SportsSpotlightItem.TYPE_TRENDING_STORY));
        assertThat(indexOfType(ranked, SportsSpotlightItem.TYPE_TRENDING_STORY))
                .isGreaterThan(indexOfType(ranked, SportsSpotlightItem.TYPE_MATCH_RESULT));
    }

    @Test
    @DisplayName("Ranks corroborated, fresh stories above weakly evidenced ones")
    void corroboratedStoriesRankHigher() {
        SportsNewsCard strong = trendingCard("news-strong", "Football title race tightens after derby win", 7);
        SportsNewsCard weak = trendingCard("news-weak", "Tennis player trains ahead of tournament", 1);

        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(), List.of(weak, strong),
                List.of(), List.of(), List.of(), false, now, 10));

        assertThat(ranked.get(0).news().id()).isEqualTo("news-strong");
        assertThat(ranked.get(0).rankReasons()).contains("CORROBORATED_BY_7");
    }

    @Test
    @DisplayName("Never places two cards about the same event next to each other")
    void avoidsAdjacentSameEventCards() {
        SportsNewsCard first = trendingCard("news-a", "Same story headline about a cricket final", 5);
        SportsNewsCard second = trendingCard("news-b", "Same story headline about a cricket final", 4);
        second = new SportsNewsCard(second.id(), second.title(), second.summary(), second.url(),
                null, second.sourceName(), second.publisherDomain(), second.publishedAt(),
                second.collectedAt(), second.publishedAtConfidence(), second.sportTopic(),
                second.sportTopicLabel(), second.isBreaking(), second.breakingNewsState(),
                second.corroborationCount(), second.corroborationStrength(),
                second.publisherReliabilityScore(), second.eventImpactScore(),
                "cluster-shared", second.relatedPublisherDomains(), second.factualScore());

        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(), List.of(first, second),
                List.of(liveMatch("m-live", 1)), List.of(), List.of(), false, now, 10));

        for (int i = 0; i + 1 < ranked.size(); i++) {
            assertThat(ranked.get(i).eventGroupKey())
                    .as("adjacent cards %d and %d", i, i + 1)
                    .isNotEqualTo(ranked.get(i + 1).eventGroupKey());
        }
    }

    @Test
    @DisplayName("Marks a stale live snapshot and penalises it in the ranking")
    void staleLiveIsMarkedAndDemoted() {
        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(),
                List.of(),
                List.of(liveMatch("m-live", 1)), List.of(), List.of(), true, now, 10));

        SportsSpotlightItem live = ranked.stream()
                .filter(item -> SportsSpotlightItem.TYPE_LIVE_MATCH.equals(item.type()))
                .findFirst().orElseThrow();
        assertThat(live.stale()).isTrue();
        assertThat(live.rankReasons()).contains("STALE_SNAPSHOT");
    }

    @Test
    @DisplayName("Names the winner only when the provider result text names the team")
    void namesWinnerOnlyFromProviderText() {
        SportsSpotlightItem named = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(), List.of(), List.of(), List.of(),
                List.of(resultMatch("m-res", 3)), false, now, 10)).get(0);
        assertThat(named.winnerLabel()).isEqualTo("India");

        CricketMatch ambiguous = new CricketMatch("m-res-2", "Alpha vs Beta",
                List.of(new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null)),
                null, "Series", "Venue", OffsetDateTime.ofInstant(now.minusSeconds(3600), ZoneOffset.UTC),
                CricketMatchStatus.COMPLETED, new CricketScore("20.0", 150, 4, "Match completed", 150, 140),
                List.of(), true, null, "COMPLETED");

        SportsSpotlightItem unnamed = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(), List.of(), List.of(), List.of(),
                List.of(ambiguous), false, now, 10)).get(0);
        assertThat(unnamed.winnerLabel()).isNull();
    }

    @Test
    @DisplayName("Produces a transparent why-it-matters line without claiming popularity")
    void explainsWhyItMatters() {
        SportsSpotlightItem trending = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(), List.of(trendingCard("news-t", "Football club signs record striker", 4)),
                List.of(), List.of(), List.of(), false, now, 10)).get(0);

        assertThat(trending.whyItMatters()).isNotBlank();
        assertThat(trending.whyItMatters().toLowerCase()).doesNotContain("popular");
        assertThat(trending.whyItMatters().toLowerCase()).doesNotContain("trending");
    }

    @Test
    @DisplayName("Bounds the feed to the requested number of cards")
    void boundsFeedSize() {
        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(breakingCard("n1", "Breaking one about a cricket final", 5),
                        breakingCard("n2", "Breaking two about a cricket final", 4)),
                List.of(trendingCard("n3", "Trending one about football final", 3),
                        trendingCard("n4", "Trending two about tennis final", 2)),
                List.of(liveMatch("m1", 1)), List.of(upcomingMatch("m2", 12)),
                List.of(resultMatch("m3", 4)), false, now, 3));

        assertThat(ranked).hasSizeLessThanOrEqualTo(3);
    }

    @Test
    @DisplayName("Keeps the feed combined: verified news is always represented")
    void keepsNewsInTheFeed() {
        List<CricketMatch> manyMatches = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            manyMatches.add(liveMatch("m-" + i, 1));
        }

        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(),
                List.of(trendingCard("n1", "Football title race tightens after derby win", 3),
                        trendingCard("n2", "Tennis star wins a grass court title", 2),
                        trendingCard("n3", "Hockey side wins the junior world cup final", 4),
                        trendingCard("n4", "Basketball playoffs tighten before the final", 3)),
                manyMatches, List.of(), List.of(), false, now, 12));

        assertThat(ranked).hasSize(12);
        long newsCards = ranked.stream()
                .filter(item -> SportsSpotlightItem.TYPE_TRENDING_STORY.equals(item.type())
                        || SportsSpotlightItem.TYPE_BREAKING_NEWS.equals(item.type()))
                .count();
        // The match cards score higher, but the feed still carries verified news.
        assertThat(newsCards).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("Does not invent news when the backend has none")
    void doesNotInventNews() {
        List<SportsSpotlightItem> ranked = ranker.rank(new SportsSpotlightRanker.RankInput(
                List.of(), List.of(),
                List.of(liveMatch("m1", 1), liveMatch("m2", 2)),
                List.of(upcomingMatch("m3", 5)), List.of(resultMatch("m4", 3)),
                false, now, 12));

        assertThat(ranked).noneMatch(item -> item.news() != null);
    }

    private int indexOfType(List<SportsSpotlightItem> items, String type) {
        for (int i = 0; i < items.size(); i++) {
            if (type.equals(items.get(i).type())) {
                return i;
            }
        }
        return -1;
    }

    private SportsNewsCard breakingCard(String id, String title, int corroboration) {
        return new SportsNewsCard(id, title, "Verified summary", "https://example.com/" + id,
                null, "Example Sports Desk", "example.com", now.minusSeconds(600), now.minusSeconds(300),
                "EXACT", "CRICKET", "Cricket", true, "BREAKING", corroboration, "MODERATE",
                85.0, 0.8, null, List.of("example.com", "second-source.com"), 0.82);
    }

    private SportsNewsCard trendingCard(String id, String title, int corroboration) {
        return new SportsNewsCard(id, title, "Verified summary", "https://example.com/" + id,
                null, "Example Sports Desk", "example.com", now.minusSeconds(900), now.minusSeconds(300),
                "EXACT", "FOOTBALL", "Football", false, "NORMAL", corroboration, "DEVELOPING",
                75.0, 0.4, null, List.of("example.com"), 0.71);
    }

    private CricketMatch liveMatch(String id, int hoursAgo) {
        return new CricketMatch(id, "India vs Australia",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null)),
                null, "World Test Championship", "Wankhede Stadium",
                OffsetDateTime.ofInstant(now.minusSeconds(hoursAgo * 3600L), ZoneOffset.UTC),
                CricketMatchStatus.LIVE, new CricketScore("42.3", 250, 4, null, 250, 240),
                List.of(), true, null, "LIVE");
    }

    private CricketMatch upcomingMatch(String id, int hoursAhead) {
        return new CricketMatch(id, "England vs New Zealand",
                List.of(new TeamRef("England", "ENG", null), new TeamRef("New Zealand", "NZ", null)),
                null, "Test Series", "Lord's",
                OffsetDateTime.ofInstant(now.plusSeconds(hoursAhead * 3600L), ZoneOffset.UTC),
                CricketMatchStatus.SCHEDULED, null, List.of(), false, null, "SCHEDULED");
    }

    private CricketMatch resultMatch(String id, int hoursAgo) {
        return new CricketMatch(id, "India vs Australia",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null)),
                null, "World Test Championship", "Wankhede Stadium",
                OffsetDateTime.ofInstant(now.minusSeconds(hoursAgo * 3600L), ZoneOffset.UTC),
                CricketMatchStatus.COMPLETED, new CricketScore("95.0", 401, 8, "India won by 5 wickets", 401, 350),
                List.of(), true, null, "COMPLETED");
    }
}
