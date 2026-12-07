package com.earthpulse.api.news.service;

import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NewsRankingServiceTest {

    private NewsRankingService rankingService;
    private CountryRegistry countryRegistry;

    @BeforeEach
    void setUp() {
        countryRegistry = new CountryRegistry();
        rankingService = new NewsRankingService(countryRegistry);
    }

    private NewsArticleDto createArticle(String id, String title, String domain, String sourceCountry, Instant publishedAt, EventCorrelationDto correlation) {
        return new NewsArticleDto(
                id,
                title,
                "https://" + domain + "/" + id,
                null,
                domain,
                "20261102T100000Z",
                publishedAt,
                null,
                "English",
                sourceCountry,
                "ALL",
                null,
                null,
                null,
                correlation
        );
    }

    @Test
    @DisplayName("Identifies near-duplicate wire stories and computes truthful corroboration counts")
    void shouldClusterDuplicatesAndCountCorroboratingSources() {
        Instant now = Instant.now();

        // 3 distinct outlets reporting on the exact same earthquake event
        NewsArticleDto art1 = createArticle("art-1", "Magnitude 6.8 earthquake strikes offshore northeastern Japan", "reuters.com", "US", now, null);
        NewsArticleDto art2 = createArticle("art-2", "Magnitude 6.8 earthquake strikes off northeastern Japan coast", "apnews.com", "US", now, null);
        NewsArticleDto art3 = createArticle("art-3", "Strong 6.8 magnitude earthquake strikes offshore northeastern Japan", "nhk.or.jp", "JA", now, null);

        // 1 independent, unrelated story
        NewsArticleDto art4 = createArticle("art-4", "Global renewable energy capacity hits record high", "bloomberg.com", "US", now, null);

        List<NewsArticleDto> ranked = rankingService.rankAndDeduplicate(
                List.of(art1, art2, art3, art4),
                null,
                NewsTopicCategory.ALL,
                "ranked"
        );

        assertThat(ranked).hasSize(4);

        // Find the primary representative of the earthquake cluster
        NewsArticleDto primaryQuake = ranked.stream()
                .filter(a -> a.id().equals("art-1"))
                .findFirst()
                .orElseThrow();

        // Must count 3 independent domains (reuters, apnews, nhk) without fabricating fake metrics
        assertThat(primaryQuake.corroborationCount()).isEqualTo(3);

        // The unrelated renewable energy story has corroboration count = 1
        NewsArticleDto energyStory = ranked.stream()
                .filter(a -> a.id().equals("art-4"))
                .findFirst()
                .orElseThrow();
        assertThat(energyStory.corroborationCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Awards recency bonus with truthful temporal decay")
    void shouldAwardRecencyBonus() {
        Instant now = Instant.now();
        Instant oneHourAgo = now.minus(1, ChronoUnit.HOURS);
        Instant threeDaysAgo = now.minus(3, ChronoUnit.DAYS);

        NewsArticleDto freshArticle = createArticle("fresh", "Semiconductor investment conference convenes", "example.com", "US", oneHourAgo, null);
        NewsArticleDto oldArticle = createArticle("old", "Semiconductor investment conference convenes", "example.com", "US", threeDaysAgo, null);

        double freshScore = rankingService.computeArticleScore(freshArticle, null, NewsTopicCategory.ALL, 1, now);
        double oldScore = rankingService.computeArticleScore(oldArticle, null, NewsTopicCategory.ALL, 1, now);

        assertThat(freshScore).isGreaterThan(oldScore);
    }

    @Test
    @DisplayName("Elevates topic-relevant articles when category filter is active")
    void shouldElevateTopicRelevantArticles() {
        Instant now = Instant.now();

        NewsArticleDto aiArticle = createArticle("tech-1", "Open-source artificial intelligence lab releases revolutionary reasoning model", "techcrunch.com", "US", now, null);
        NewsArticleDto genericArticle = createArticle("gen-1", "City council approves annual road maintenance budget", "localnews.com", "US", now, null);

        double aiScoreInTech = rankingService.computeArticleScore(aiArticle, null, NewsTopicCategory.TECH, 1, now);
        double genericScoreInTech = rankingService.computeArticleScore(genericArticle, null, NewsTopicCategory.TECH, 1, now);

        assertThat(aiScoreInTech).isGreaterThan(genericScoreInTech);
    }

    @Test
    @DisplayName("Differentiates country publisher and geographic subject relevance")
    void shouldDifferentiateCountryPublisherAndSubject() {
        Instant now = Instant.now();
        CountryRegistry.CountryDefinition india = countryRegistry.resolve("IN").orElseThrow();

        // 1. Both publisher and subject match (Domestic covering domestic)
        NewsArticleDto domesticDomestic = createArticle("in-1", "Reserve Bank of India maintains repo rate amid economic growth", "thehindu.com", "IN", now, null);

        // 2. Foreign press covering India (Subject match only)
        NewsArticleDto foreignSubject = createArticle("in-2", "Foreign investors expand commitments to India tech startups", "ft.com", "UK", now, null);

        // 3. Domestic press covering foreign event (Publisher match only)
        NewsArticleDto domesticForeign = createArticle("in-3", "French presidential election enters decisive final round", "timesofindia.indiatimes.com", "IN", now, null);

        // 4. Completely unrelated
        NewsArticleDto unrelated = createArticle("un-1", "Canadian lumber exports increase following trade resolution", "globeandmail.com", "CA", now, null);

        double score1 = rankingService.computeArticleScore(domesticDomestic, india, NewsTopicCategory.ALL, 1, now);
        double score2 = rankingService.computeArticleScore(foreignSubject, india, NewsTopicCategory.ALL, 1, now);
        double score3 = rankingService.computeArticleScore(domesticForeign, india, NewsTopicCategory.ALL, 1, now);
        double score4 = rankingService.computeArticleScore(unrelated, india, NewsTopicCategory.ALL, 1, now);

        assertThat(score1).isGreaterThan(score2);
        assertThat(score2).isGreaterThan(score3);
        assertThat(score3).isGreaterThan(score4);
    }

    @Test
    @DisplayName("Grants ranking credit for verified ground truth natural hazard event correlation")
    void shouldAwardEventCorrelationCredit() {
        Instant now = Instant.now();

        EventCorrelationDto strongCorrelation = new EventCorrelationDto(
                "eq-123", "M 6.4 - Hualien, Taiwan", "disaster", Instant.parse("2026-11-02T09:00:00Z"),
                24.0, 121.6, "STRONG_MATCH", 0.88, List.of("HAZARD_MATCH", "COORDINATES"), "Correlated seismic event", 20.0
        );

        NewsArticleDto correlatedArt = createArticle("art-corr", "Earthquake strikes eastern Taiwan triggering emergency response", "focus.tw", "TW", now, strongCorrelation);
        NewsArticleDto uncorrectedArt = createArticle("art-uncorr", "Earthquake strikes eastern Taiwan triggering emergency response", "focus.tw", "TW", now, null);

        double scoreWithCorrelation = rankingService.computeArticleScore(correlatedArt, null, NewsTopicCategory.ALL, 1, now);
        double scoreWithoutCorrelation = rankingService.computeArticleScore(uncorrectedArt, null, NewsTopicCategory.ALL, 1, now);

        assertThat(scoreWithCorrelation).isGreaterThan(scoreWithoutCorrelation);
    }

    @Test
    @DisplayName("Sorts deterministically by ranked score or chronologically by latest mode")
    void shouldSortDeterministicallyByMode() {
        Instant now = Instant.now();
        Instant hour1 = now.minus(1, ChronoUnit.HOURS);
        Instant hour5 = now.minus(5, ChronoUnit.HOURS);

        EventCorrelationDto correlation = new EventCorrelationDto(
                "dis-1", "Typhoon Approaching Coast", "disaster", now,
                15.0, 120.0, "STRONG_MATCH", 0.90, List.of("HAZARD"), "Strong match", 10.0
        );

        // Older article with strong correlation (higher score)
        NewsArticleDto highRankOlder = createArticle("art-high", "Typhoon emergency declared along coastline", "news1.com", "US", hour5, correlation);
        // Newer article without correlation (lower score)
        NewsArticleDto lowRankNewer = createArticle("art-low", "Municipal tree planting ceremony held in park", "news2.com", "US", hour1, null);

        // In 'ranked' mode: highRankOlder comes first due to strong correlation and score
        List<NewsArticleDto> rankedList = rankingService.rankAndDeduplicate(
                List.of(lowRankNewer, highRankOlder), null, NewsTopicCategory.ALL, "ranked"
        );
        assertThat(rankedList.get(0).id()).isEqualTo("art-high");

        // In 'latest' mode: lowRankNewer comes first because it was published more recently
        List<NewsArticleDto> latestList = rankingService.rankAndDeduplicate(
                List.of(lowRankNewer, highRankOlder), null, NewsTopicCategory.ALL, "latest"
        );
        assertThat(latestList.get(0).id()).isEqualTo("art-low");
    }

    // =========================================================================
    // Phase 13E — Personalized News Intelligence Tests
    // =========================================================================

    @Test
    @DisplayName("Phase 13E: Grants ranking boost to articles matching user interests when personalization is enabled")
    void shouldAwardPersonalizationBoostWhenEnabled() {
        Instant now = Instant.now();

        NewsArticleDto techArticle = createArticle("tech-art", "Next-generation artificial intelligence semiconductor unveiled", "techhub.com", "US", now, null);
        NewsArticleDto sportsArticle = createArticle("sports-art", "Marathon runners complete championship course", "sports.com", "US", now, null);

        java.util.Set<NewsTopicCategory> interests = java.util.Set.of(NewsTopicCategory.TECH);

        // Compute scores with personalization enabled
        double techPersonalized = rankingService.computeArticleScore(techArticle, null, NewsTopicCategory.ALL, interests, true, 1, now);
        double sportsPersonalized = rankingService.computeArticleScore(sportsArticle, null, NewsTopicCategory.ALL, interests, true, 1, now);

        // Tech article receives boost; Sports article receives 0 interest boost
        assertThat(techPersonalized).isGreaterThan(sportsPersonalized);

        // Calculate standalone interest scores
        double techInterestScore = rankingService.calculateInterestScore(techArticle, interests, NewsTopicCategory.ALL, true);
        double sportsInterestScore = rankingService.calculateInterestScore(sportsArticle, interests, NewsTopicCategory.ALL, true);

        assertThat(techInterestScore).isEqualTo(0.15);
        assertThat(sportsInterestScore).isEqualTo(0.0);
    }

    @Test
    @DisplayName("Phase 13E: Restores exact default ranking when personalization is disabled or interests empty")
    void shouldRestoreDefaultRankingWhenDisabledOrEmpty() {
        Instant now = Instant.now();

        NewsArticleDto techArticle = createArticle("tech-art", "Semiconductor manufacturing plant opens in Texas", "techhub.com", "US", now, null);

        double defaultScore = rankingService.computeArticleScore(techArticle, null, NewsTopicCategory.ALL, 1, now);
        double disabledScore = rankingService.computeArticleScore(techArticle, null, NewsTopicCategory.ALL, java.util.Set.of(NewsTopicCategory.TECH), false, 1, now);
        double emptyInterestsScore = rankingService.computeArticleScore(techArticle, null, NewsTopicCategory.ALL, java.util.Collections.emptySet(), true, 1, now);

        assertThat(disabledScore).isEqualTo(defaultScore);
        assertThat(emptyInterestsScore).isEqualTo(defaultScore);
    }

    @Test
    @DisplayName("Phase 13E: Awards multi-interest convergence bonus when article matches 2+ interests")
    void shouldAwardMultiInterestConvergenceBonus() {
        Instant now = Instant.now();

        // Article covering both AI (TECH) and Federal Reserve / Inflation (FINANCE)
        NewsArticleDto multiArticle = createArticle("multi-1", "Federal reserve evaluates artificial intelligence impacts on inflation and banking", "wsj.com", "US", now, null);
        NewsArticleDto singleArticle = createArticle("single-1", "Federal reserve announces updated benchmark interest rates", "wsj.com", "US", now, null);

        java.util.Set<NewsTopicCategory> interests = java.util.Set.of(NewsTopicCategory.TECH, NewsTopicCategory.FINANCE);

        double multiInterestScore = rankingService.calculateInterestScore(multiArticle, interests, NewsTopicCategory.ALL, true);
        double singleInterestScore = rankingService.calculateInterestScore(singleArticle, interests, NewsTopicCategory.ALL, true);

        assertThat(multiInterestScore).isEqualTo(0.20);
        assertThat(singleInterestScore).isEqualTo(0.15);
    }

    @Test
    @DisplayName("Phase 13E: Prevents double-counting when explicit topic filter matches user interest")
    void shouldAvoidDoubleCountingWithExplicitTopicFilter() {
        Instant now = Instant.now();

        NewsArticleDto aiArticle = createArticle("ai-1", "Artificial intelligence technology breakthrough announced", "techcrunch.com", "US", now, null);

        // When explicit topic is TECH and user interest is TECH:
        // Topic score already awards 0.20 for direct topic alignment.
        // Interest score should award mild reinforcement (0.05) rather than full 0.15 to prevent double-counting.
        double interestScoreInTech = rankingService.calculateInterestScore(
                aiArticle,
                java.util.Set.of(NewsTopicCategory.TECH),
                NewsTopicCategory.TECH,
                true
        );
        assertThat(interestScoreInTech).isEqualTo(0.05);

        // But if article ALSO matches another interest (e.g., FINANCE) outside the explicit topic filter:
        NewsArticleDto aiFinanceArticle = createArticle("ai-fin", "Artificial intelligence fintech company receives major banking license", "techcrunch.com", "US", now, null);
        double interestScoreCrossDomain = rankingService.calculateInterestScore(
                aiFinanceArticle,
                java.util.Set.of(NewsTopicCategory.TECH, NewsTopicCategory.FINANCE),
                NewsTopicCategory.TECH,
                true
        );
        assertThat(interestScoreCrossDomain).isEqualTo(0.15);
    }

    @Test
    @DisplayName("Phase 13E: Normalization ensures total score never exceeds 1.0 even with maximum signals")
    void shouldClampScoreToMaximumOne() {
        Instant now = Instant.now();

        EventCorrelationDto strongCorrelation = new EventCorrelationDto(
                "eq-1", "M 7.2 earthquake", "disaster", now,
                35.0, 139.0, "STRONG_MATCH", 0.95, List.of("HAZARD"), "Strong match", 5.0
        );

        // Article with fresh recency (0.35), domestic publisher & subject (0.20), explicit topic match (0.20),
        // strong event correlation (0.20), corroboration (0.15), and multi-interest match (0.20)
        // Total un-clamped would be 1.30
        NewsArticleDto maxSignalsArticle = createArticle(
                "max-art",
                "Earthquake disaster emergency declared as tsunami warnings issued for coastal Japan",
                "nhk.or.jp",
                "JA",
                now,
                strongCorrelation
        );

        CountryRegistry.CountryDefinition japan = countryRegistry.resolve("JP").orElse(null);
        java.util.Set<NewsTopicCategory> interests = java.util.Set.of(NewsTopicCategory.DISASTER, NewsTopicCategory.ENVIRONMENT);

        double totalScore = rankingService.computeArticleScore(
                maxSignalsArticle,
                japan,
                NewsTopicCategory.DISASTER,
                interests,
                true,
                3,
                now
        );

        assertThat(totalScore).isLessThanOrEqualTo(1.0);
        assertThat(totalScore).isGreaterThanOrEqualTo(0.0);
    }

    @Test
    @DisplayName("Phase 13E: Latest News sorting remains purely chronological even when personalization is active")
    void shouldKeepLatestNewsStrictlyChronologicalWithPersonalization() {
        Instant now = Instant.now();
        Instant hour1 = now.minus(1, ChronoUnit.HOURS);
        Instant hour4 = now.minus(4, ChronoUnit.HOURS);

        // Older article matches user's preferred interest (TECH)
        NewsArticleDto olderTechArticle = createArticle("art-old-tech", "Artificial intelligence model released", "tech.com", "US", hour4, null);
        // Newer article matches nothing
        NewsArticleDto newerGeneralArticle = createArticle("art-new-gen", "Local museum reopens after renovation", "general.com", "US", hour1, null);

        java.util.Set<NewsTopicCategory> interests = java.util.Set.of(NewsTopicCategory.TECH);

        // In 'latest' mode: newerGeneralArticle MUST come first despite olderTechArticle having higher personalized score
        List<NewsArticleDto> latestList = rankingService.rankAndDeduplicate(
                List.of(olderTechArticle, newerGeneralArticle),
                null,
                NewsTopicCategory.ALL,
                interests,
                true,
                "latest"
        );

        assertThat(latestList.get(0).id()).isEqualTo("art-new-gen");
        assertThat(latestList.get(1).id()).isEqualTo("art-old-tech");

        // In 'ranked' mode: olderTechArticle jumps ahead due to personalized interest boost
        List<NewsArticleDto> rankedList = rankingService.rankAndDeduplicate(
                List.of(olderTechArticle, newerGeneralArticle),
                null,
                NewsTopicCategory.ALL,
                interests,
                true,
                "ranked"
        );

        assertThat(rankedList.get(0).id()).isEqualTo("art-old-tech");
        assertThat(rankedList.get(1).id()).isEqualTo("art-new-gen");
    }
}
