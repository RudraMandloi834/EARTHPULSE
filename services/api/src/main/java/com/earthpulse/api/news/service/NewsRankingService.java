package com.earthpulse.api.news.service;

import com.earthpulse.api.news.dto.NewsArticleDto;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Transparent, deterministic story ranking and corroboration engine.
 *
 * Evaluates available ground-truth evidence:
 * 1. Publication recency (decay based on actual publication or crawl timestamps)
 * 2. Topic keyword relevance
 * 3. Country relevance (evaluating publisher origin and geographic subject separately)
 * 4. Verified physical hazard event correlation (Phase 13B)
 * 5. Independent-source corroboration (clustering duplicate wire reports without fabricating trend metrics)
 */
@Service
public class NewsRankingService {

    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "from", "that", "this", "after", "says", "near", "over",
            "into", "about", "will", "have", "more", "been", "amid", "could", "would", "their"
    );

    private final CountryRegistry countryRegistry;

    public NewsRankingService(CountryRegistry countryRegistry) {
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
    }

    public List<NewsArticleDto> rankAndDeduplicate(
            List<NewsArticleDto> articles,
            CountryRegistry.CountryDefinition selectedCountry,
            NewsTopicCategory selectedTopic,
            String sortBy
    ) {
        return rankAndDeduplicate(articles, selectedCountry, selectedTopic, Collections.emptySet(), false, sortBy);
    }

    /**
     * Ranks and deduplicates news articles using multi-factor evidence plus optional personalized interest matching.
     *
     * @param articles list of raw or enriched articles
     * @param selectedCountry sovereign country definition or null
     * @param selectedTopic topic category or ALL
     * @param userInterests set of preferred topic categories
     * @param personalized whether personalized interest ranking is enabled
     * @param sortBy sort mode: "ranked" (default) or "latest" (chronological)
     * @return scored and sorted list of articles
     */
    public List<NewsArticleDto> rankAndDeduplicate(
            List<NewsArticleDto> articles,
            CountryRegistry.CountryDefinition selectedCountry,
            NewsTopicCategory selectedTopic,
            Set<NewsTopicCategory> userInterests,
            boolean personalized,
            String sortBy
    ) {
        if (articles == null || articles.isEmpty()) {
            return Collections.emptyList();
        }

        // 1. Cluster near-duplicates and count independent corroborating sources
        Map<String, Integer> clusterCounts = computeCorroborationCounts(articles);
        Set<String> clusteredDuplicates = identifySecondaryDuplicates(articles);

        // 2. Score each article deterministically
        Instant now = Instant.now();
        List<NewsArticleDto> scoredArticles = new ArrayList<>(articles.size());

        for (NewsArticleDto art : articles) {
            int corroboration = clusterCounts.getOrDefault(art.id(), 1);
            double score = computeArticleScore(art, selectedCountry, selectedTopic, userInterests, personalized, corroboration, now);
            scoredArticles.add(art.withRanking(score, corroboration));
        }

        // 3. Sort according to mode
        boolean isLatest = "latest".equalsIgnoreCase(sortBy);

        scoredArticles.sort((a, b) -> {
            boolean aIsDup = clusteredDuplicates.contains(a.id());
            boolean bIsDup = clusteredDuplicates.contains(b.id());

            // Primary stories precede clustered secondary duplicates
            if (aIsDup != bIsDup) {
                return aIsDup ? 1 : -1;
            }

            if (isLatest) {
                // Latest mode: purely chronological (personalization must never alter chronological ordering)
                Instant timeA = a.publishedAt() != null ? a.publishedAt() : Instant.EPOCH;
                Instant timeB = b.publishedAt() != null ? b.publishedAt() : Instant.EPOCH;
                int cmp = timeB.compareTo(timeA);
                if (cmp != 0) return cmp;
                return Double.compare(
                        b.rankingScore() != null ? b.rankingScore() : 0.0,
                        a.rankingScore() != null ? a.rankingScore() : 0.0
                );
            } else {
                // Ranked mode: score descending, secondary by publication time
                double scoreA = a.rankingScore() != null ? a.rankingScore() : 0.0;
                double scoreB = b.rankingScore() != null ? b.rankingScore() : 0.0;
                int scoreCmp = Double.compare(scoreB, scoreA);
                if (scoreCmp != 0) return scoreCmp;

                Instant timeA = a.publishedAt() != null ? a.publishedAt() : Instant.EPOCH;
                Instant timeB = b.publishedAt() != null ? b.publishedAt() : Instant.EPOCH;
                return timeB.compareTo(timeA);
            }
        });

        return scoredArticles;
    }

    /**
     * Computes the transparent multi-factor score for an article with default ranking (no personalization).
     */
    public double computeArticleScore(
            NewsArticleDto art,
            CountryRegistry.CountryDefinition selectedCountry,
            NewsTopicCategory selectedTopic,
            int corroborationCount,
            Instant referenceTime
    ) {
        return computeArticleScore(art, selectedCountry, selectedTopic, Collections.emptySet(), false, corroborationCount, referenceTime);
    }

    /**
     * Computes the transparent multi-factor score for an article including personalized interest matching.
     */
    public double computeArticleScore(
            NewsArticleDto art,
            CountryRegistry.CountryDefinition selectedCountry,
            NewsTopicCategory selectedTopic,
            Set<NewsTopicCategory> userInterests,
            boolean personalized,
            int corroborationCount,
            Instant referenceTime
    ) {
        double recencyScore = calculateRecencyScore(art, referenceTime);
        double topicScore = calculateTopicScore(art, selectedTopic);
        double countryScore = calculateCountryScore(art, selectedCountry);
        double eventScore = calculateEventCorrelationScore(art);
        double corroborationScore = calculateCorroborationScore(corroborationCount);
        double interestScore = calculateInterestScore(art, userInterests, selectedTopic, personalized);

        double total = recencyScore + topicScore + countryScore + eventScore + corroborationScore + interestScore;
        return Math.round(Math.min(1.0, Math.max(0.0, total)) * 100.0) / 100.0;
    }

    /**
     * Computes deterministic interest-match boost for personalized news ranking.
     *
     * Principles:
     * - Articles matching selected interests receive a deterministic boost.
     * - Articles unrelated to selected interests receive 0.0 bonus.
     * - Disabling personalization (personalized == false) returns 0.0.
     * - Avoids double-counting existing topic relevance when an explicit topic filter is active.
     */
    public double calculateInterestScore(
            NewsArticleDto art,
            Set<NewsTopicCategory> userInterests,
            NewsTopicCategory selectedTopic,
            boolean personalized
    ) {
        if (!personalized || userInterests == null || userInterests.isEmpty() || art == null) {
            return 0.0;
        }

        Set<NewsTopicCategory> matchedInterests = new HashSet<>();
        for (NewsTopicCategory cat : userInterests) {
            if (cat != null && cat != NewsTopicCategory.ALL && cat.matchesHeadline(art.title())) {
                matchedInterests.add(cat);
            }
        }

        if (matchedInterests.isEmpty()) {
            return 0.0;
        }

        // When an explicit topic is selected and matches, topicScore already grants 0.20.
        // To prevent double-counting:
        if (selectedTopic != null && selectedTopic != NewsTopicCategory.ALL) {
            boolean matchedOther = matchedInterests.stream().anyMatch(cat -> cat != selectedTopic);
            if (matchedOther) {
                return 0.15; // Additional cross-domain interest match beyond explicit topic
            } else {
                return 0.05; // Mild reinforcement for interest aligning with explicit topic
            }
        }

        // Global / ALL topic mode: full interest match scoring
        if (matchedInterests.size() >= 2) {
            return 0.20; // Multi-interest convergence
        }
        return 0.15; // Single direct interest match
    }

    private double calculateRecencyScore(NewsArticleDto art, Instant referenceTime) {
        Instant articleTime = art.publishedAt();
        if (articleTime == null) {
            return 0.05; // Modest default when publication timestamp is unverified
        }

        long diffMinutes = Duration.between(articleTime, referenceTime).toMinutes();
        if (diffMinutes < 0) {
            diffMinutes = 0; // Future timestamp clock drift safeguard
        }

        if (diffMinutes <= 180) {        // <= 3 hours
            return 0.35;
        } else if (diffMinutes <= 720) { // <= 12 hours
            return 0.28;
        } else if (diffMinutes <= 1440) { // <= 24 hours
            return 0.20;
        } else if (diffMinutes <= 2880) { // <= 48 hours
            return 0.12;
        } else if (diffMinutes <= 10080) { // <= 7 days
            return 0.05;
        } else {
            return 0.02;
        }
    }

    private double calculateTopicScore(NewsArticleDto art, NewsTopicCategory selectedTopic) {
        if (selectedTopic == null || selectedTopic == NewsTopicCategory.ALL) {
            return 0.10; // Neutral baseline
        }
        if (selectedTopic.matchesHeadline(art.title())) {
            return 0.20; // Direct topic alignment
        }
        return 0.05;
    }

    private double calculateCountryScore(NewsArticleDto art, CountryRegistry.CountryDefinition selectedCountry) {
        if (selectedCountry == null) {
            return 0.10; // Neutral baseline when in global mode
        }

        boolean publisherMatch = countryRegistry.isPublisherCountryMatch(art.sourceCountry(), selectedCountry);
        boolean subjectMatch = countryRegistry.isSubjectCountryMatch(art.title(), selectedCountry);

        if (publisherMatch && subjectMatch) {
            return 0.20; // Domestic press covering domestic event
        } else if (subjectMatch) {
            return 0.15; // International press covering event in this country
        } else if (publisherMatch) {
            return 0.10; // Domestic press covering general/world event
        }
        return 0.05;
    }

    private double calculateEventCorrelationScore(NewsArticleDto art) {
        if (art.correlatedEvent() == null) {
            return 0.0;
        }
        String confidence = art.correlatedEvent().confidence();
        if ("STRONG_MATCH".equalsIgnoreCase(confidence)) {
            return 0.20;
        } else if ("POSSIBLE_MATCH".equalsIgnoreCase(confidence)) {
            return 0.10;
        }
        return 0.05;
    }

    private double calculateCorroborationScore(int corroborationCount) {
        if (corroborationCount >= 3) {
            return 0.15; // Corroborated by 3+ independent sources in the feed
        } else if (corroborationCount == 2) {
            return 0.10; // Corroborated by 2 independent sources
        }
        return 0.0;
    }

    /**
     * Groups articles by headline similarity and counts distinct domains covering the story.
     */
    private Map<String, Integer> computeCorroborationCounts(List<NewsArticleDto> articles) {
        Map<String, Integer> counts = new HashMap<>();
        List<Set<String>> tokenSets = new ArrayList<>(articles.size());

        for (NewsArticleDto art : articles) {
            tokenSets.add(extractSignificantTokens(art.title()));
        }

        for (int i = 0; i < articles.size(); i++) {
            NewsArticleDto a = articles.get(i);
            Set<String> tokensA = tokenSets.get(i);
            Set<String> corroboratingDomains = new HashSet<>();
            if (a.domain() != null && !a.domain().isBlank()) {
                corroboratingDomains.add(a.domain().toLowerCase(Locale.ROOT));
            }

            for (int j = 0; j < articles.size(); j++) {
                if (i == j) continue;
                NewsArticleDto b = articles.get(j);
                Set<String> tokensB = tokenSets.get(j);

                if (areHeadlinesSimilar(tokensA, tokensB)) {
                    if (b.domain() != null && !b.domain().isBlank()) {
                        corroboratingDomains.add(b.domain().toLowerCase(Locale.ROOT));
                    }
                }
            }
            counts.put(a.id(), Math.max(1, corroboratingDomains.size()));
        }

        return counts;
    }

    /**
     * Identifies secondary duplicates in the same cluster so they can be de-emphasized.
     */
    private Set<String> identifySecondaryDuplicates(List<NewsArticleDto> articles) {
        Set<String> secondaryDuplicates = new HashSet<>();
        List<Set<String>> tokenSets = new ArrayList<>(articles.size());

        for (NewsArticleDto art : articles) {
            tokenSets.add(extractSignificantTokens(art.title()));
        }

        for (int i = 0; i < articles.size(); i++) {
            if (secondaryDuplicates.contains(articles.get(i).id())) {
                continue;
            }
            Set<String> tokensA = tokenSets.get(i);

            for (int j = i + 1; j < articles.size(); j++) {
                if (secondaryDuplicates.contains(articles.get(j).id())) {
                    continue;
                }
                Set<String> tokensB = tokenSets.get(j);

                if (areHeadlinesSimilar(tokensA, tokensB)) {
                    // Mark the later one as secondary duplicate
                    secondaryDuplicates.add(articles.get(j).id());
                }
            }
        }

        return secondaryDuplicates;
    }

    private boolean areHeadlinesSimilar(Set<String> tokensA, Set<String> tokensB) {
        if (tokensA.isEmpty() || tokensB.isEmpty()) return false;
        int intersectionSize = 0;
        for (String t : tokensA) {
            if (tokensB.contains(t)) {
                intersectionSize++;
            }
        }
        int unionSize = tokensA.size() + tokensB.size() - intersectionSize;
        if (unionSize == 0) return false;

        double jaccard = (double) intersectionSize / unionSize;
        return jaccard >= 0.55 || (intersectionSize >= 4 && (double) intersectionSize / Math.min(tokensA.size(), tokensB.size()) >= 0.70);
    }

    private Set<String> extractSignificantTokens(String title) {
        if (title == null || title.isBlank()) return Collections.emptySet();
        String cleaned = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ");
        String[] words = cleaned.split("\\s+");
        Set<String> tokens = new HashSet<>();
        for (String w : words) {
            if (w.length() >= 4 && !STOP_WORDS.contains(w)) {
                tokens.add(w);
            }
        }
        return tokens;
    }
}
