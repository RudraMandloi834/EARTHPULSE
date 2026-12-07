package com.earthpulse.api.discovery.service;

import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.RelevanceReasonDto;
import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator.ValidatedPreferences;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine.CandidateArticle;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine.DiscoveryFilterCriteria;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine.RankedDiscoveryResult;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.GeographicRelevanceEngine;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PersonalizedRelevanceEngineTest {

    private PersonalizedRelevanceEngine engine;
    private PersonalizedPreferenceValidator validator;

    @BeforeEach
    void setUp() {
        CountryRegistry countryRegistry = new CountryRegistry();
        GeographicKnowledgeRegistry knowledgeRegistry = new GeographicKnowledgeRegistry();
        GeographicRelevanceEngine geoRelevanceEngine = new GeographicRelevanceEngine();
        validator = new PersonalizedPreferenceValidator(countryRegistry);
        engine = new PersonalizedRelevanceEngine(countryRegistry, knowledgeRegistry, geoRelevanceEngine, validator);
    }

    private CandidateArticle makeCandidate(
            String id,
            String title,
            String url,
            String domain,
            String category,
            String countryCode,
            String stateProvince,
            String city,
            Instant publishedAt,
            int corroborationCount,
            String corroborationStrength,
            Double pubReliability,
            String breakingState,
            boolean isBreaking,
            String clusterId,
            String clusterEvolutionState,
            Double eventImpactScore,
            boolean isSyndicated,
            String syndicationClusterId
    ) {
        return new CandidateArticle(
                id, title, title + " detailed coverage.", url, domain, domain, "database",
                publishedAt, "en", category, category, Collections.emptyList(),
                countryCode, countryCode, stateProvince, city,
                null, null, city != null ? "LOCAL" : (countryCode != null ? "NATIONAL" : "UNCERTAIN"),
                isSyndicated, syndicationClusterId, 1,
                corroborationCount, corroborationStrength, pubReliability,
                breakingState, isBreaking, clusterId, clusterId != null ? "Cluster " + clusterId : null,
                clusterEvolutionState, eventImpactScore, null
        );
    }

    @Test
    @DisplayName("Prioritizes matching topics, categories, and geography with genuine relevance reasons without altering factual scores")
    void shouldRankRelevantArticlesAndPreserveFactualSignals() {
        Instant now = Instant.now();

        CandidateArticle unrelatedHighBase = makeCandidate(
                "art-1", "Regional football tournament enters final stage", "https://sports.example/1",
                "sports.example", "SPORTS", "FR", "Ile-de-France", "Paris",
                now.minus(1, ChronoUnit.HOURS), 2, "DEVELOPING", 72.0, "NORMAL", false, null, null, null, false, null
        );

        CandidateArticle matchingTechIndia = makeCandidate(
                "art-2", "Bengaluru artificial intelligence semiconductor lab announces energy breakthrough", "https://tech.example/2",
                "tech.example", "TECHNOLOGY_AI", "IN", "Karnataka", "Bengaluru",
                now.minus(4, ChronoUnit.HOURS), 3, "MODERATE", 78.0, "DEVELOPING", false, "cl-99", "ESCALATING", 68.5, false, null
        );

        ValidatedPreferences prefs = validator.validate(
                List.of("TECH"),
                List.of("TECHNOLOGY_AI"),
                List.of("IN"),
                List.of("Karnataka"),
                List.of("Bengaluru")
        );

        DiscoveryFilterCriteria criteria = new DiscoveryFilterCriteria(
                null, null, null, null, null, null, null, null,
                "ranked", "top_stories", true, true, null, null
        );

        RankedDiscoveryResult result = engine.evaluateAndRank(
                List.of(unrelatedHighBase, matchingTechIndia), prefs, criteria, now
        );

        assertThat(result.personalizationApplied()).isTrue();
        assertThat(result.chronologicalOrderPreserved()).isFalse();
        assertThat(result.items()).hasSize(2);
        assertThat(result.items().get(0).id()).isEqualTo("art-2");

        PersonalizedArticleDto top = result.items().get(0);
        // Verify factual signals are strictly preserved unaltered
        assertThat(top.corroborationCount()).isEqualTo(3);
        assertThat(top.corroborationStrength()).isEqualTo("MODERATE");
        assertThat(top.publisherReliabilityScore()).isEqualTo(78.0);
        assertThat(top.eventImpactScore()).isEqualTo(68.5);
        assertThat(top.isBreaking()).isFalse();

        // Verify personalization boost and factualScore separation
        assertThat(top.personalizationBoost()).isGreaterThan(0.0);
        assertThat(top.personalizedScore()).isGreaterThan(top.factualScore());
        assertThat(top.matchedInterests()).containsExactly("TECH");
        assertThat(top.matchedRegions()).contains("Bengaluru", "Karnataka", "IN");

        // Verify non-fabricated transparent reasons
        List<String> reasonCodes = top.relevanceReasons().stream().map(RelevanceReasonDto::code).toList();
        assertThat(reasonCodes).contains("TOPIC_MATCH", "CITY_MATCH", "DEVELOPING_EVENT", "MULTI_SOURCE_CORROBORATION");

        // Unrelated article must have 0.0 boost and no fabricated personalization reasons
        PersonalizedArticleDto second = result.items().get(1);
        assertThat(second.personalizationBoost()).isEqualTo(0.0);
        assertThat(second.personalizedScore()).isEqualTo(second.factualScore());
        assertThat(second.relevanceReasons())
                .noneMatch(r -> RelevanceReasonDto.TYPE_PERSONALIZATION.equals(r.signalType()));
    }

    @Test
    @DisplayName("Latest News mode preserves strict chronological order and zeroes personalization boost")
    void shouldPreserveChronologicalOrderInLatestMode() {
        Instant now = Instant.now();

        CandidateArticle matchingOlder = makeCandidate(
                "old-tech", "Artificial intelligence policy announced", "https://news.example/old",
                "news.example", "TECHNOLOGY_AI", "IN", null, null,
                now.minus(5, ChronoUnit.HOURS), 4, "MODERATE", 85.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle unrelatedNewer = makeCandidate(
                "new-gen", "Local school opens spring science fair", "https://local.example/new",
                "local.example", "EDUCATION", "CA", null, null,
                now.minus(15, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 60.0, "NORMAL", false, null, null, null, false, null
        );

        ValidatedPreferences prefs = validator.validate(List.of("TECH"), null, List.of("IN"), null, null);
        DiscoveryFilterCriteria latestCriteria = new DiscoveryFilterCriteria(
                null, null, null, null, null, null, null, null,
                "latest", "latest", true, true, null, null
        );

        RankedDiscoveryResult result = engine.evaluateAndRank(
                List.of(matchingOlder, unrelatedNewer), prefs, latestCriteria, now
        );

        assertThat(result.chronologicalOrderPreserved()).isTrue();
        assertThat(result.personalizationApplied()).isFalse();
        assertThat(result.items().get(0).id()).isEqualTo("new-gen");
        assertThat(result.items().get(1).id()).isEqualTo("old-tech");
        assertThat(result.items().get(0).personalizationBoost()).isEqualTo(0.0);
        assertThat(result.items().get(1).personalizationBoost()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("Explicit city discovery preserves LOCAL ahead of NATIONAL even if NATIONAL matches user interest")
    void shouldPreserveLocalityHierarchyWhenFilteringByCity() {
        Instant now = Instant.now();

        CandidateArticle nationalTech = makeCandidate(
                "nat-tech", "National government expands artificial intelligence semiconductor subsidy across India",
                "https://nat.example/1", "nat.example", "TECHNOLOGY_AI", "IN", null, null,
                now.minus(30, ChronoUnit.MINUTES), 5, "STRONG", 90.0, "BREAKING", true, "cl-nat", "ESCALATING", 80.0, false, null
        );

        CandidateArticle localCivic = makeCandidate(
                "loc-civic", "Bengaluru municipal water pipe repair disrupts downtown traffic",
                "https://loc.example/2", "loc.example", "ENERGY_INFRASTRUCTURE", "IN", "Karnataka", "Bengaluru",
                now.minus(2, ChronoUnit.HOURS), 1, "SINGLE_SOURCE", 65.0, "NORMAL", false, null, null, null, false, null
        );

        ValidatedPreferences prefs = validator.validate(List.of("TECH"), null, null, null, null);
        DiscoveryFilterCriteria cityCriteria = new DiscoveryFilterCriteria(
                "IN", "Karnataka", "Bengaluru", null, null, null, null, null,
                "ranked", "geographic", true, true, null, null
        );

        RankedDiscoveryResult result = engine.evaluateAndRank(
                List.of(nationalTech, localCivic), prefs, cityCriteria, now
        );

        assertThat(result.items()).hasSize(2);
        assertThat(result.items().get(0).id()).isEqualTo("loc-civic");
        assertThat(result.items().get(0).geographicScope()).isEqualTo("LOCAL");
        assertThat(result.items().get(1).id()).isEqualTo("nat-tech");
        assertThat(result.items().get(1).geographicScope()).isEqualTo("NATIONAL");
    }

    @Test
    @DisplayName("Deduplicates syndicated wire stories and same-cluster articles while preserving attribution")
    void shouldDeduplicateSyndicatedAndClusterArticles() {
        Instant now = Instant.now();

        CandidateArticle original = makeCandidate(
                "wire-1", "Magnitude 6.5 earthquake strikes northern coast prompting evacuations",
                "https://reuters.com/world/quake-1", "reuters.com", "DISASTERS_ACCIDENTS", "JP", null, null,
                now.minus(1, ChronoUnit.HOURS), 1, "SINGLE_SOURCE", 88.0, "BREAKING", true, "cl-quake", "ESCALATING", 75.0, false, "syn-quake-1"
        );
        CandidateArticle syndicatedCopy1 = makeCandidate(
                "wire-2", "PTI: Magnitude 6.5 earthquake strikes northern coast prompting evacuations",
                "https://mirror1.example/quake-1", "mirror1.example", "DISASTERS_ACCIDENTS", "IN", null, null,
                now.minus(50, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 62.0, "BREAKING", true, "cl-quake", "ESCALATING", 75.0, true, "syn-quake-1"
        );
        CandidateArticle nearDuplicateDifferentCluster = makeCandidate(
                "wire-3", "Strong magnitude 6.5 earthquake strikes northern coast prompting evacuations",
                "https://other.example/quake", "other.example", "DISASTERS_ACCIDENTS", "JP", null, null,
                now.minus(45, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 60.0, "NORMAL", false, null, null, null, false, null
        );

        ValidatedPreferences prefs = validator.validate(List.of("DISASTER"), null, null, null, null);
        DiscoveryFilterCriteria criteria = new DiscoveryFilterCriteria(
                null, null, null, null, null, null, null, null,
                "ranked", "top_stories", true, true, null, null
        );

        RankedDiscoveryResult result = engine.evaluateAndRank(
                List.of(syndicatedCopy1, original, nearDuplicateDifferentCluster), prefs, criteria, now
        );

        assertThat(result.items()).hasSize(1);
        assertThat(result.deduplicatedCount()).isEqualTo(2);
        PersonalizedArticleDto kept = result.items().get(0);
        // Preserves primary original link & attribution
        assertThat(kept.id()).isEqualTo("wire-1");
        assertThat(kept.canonicalUrl()).isEqualTo("https://reuters.com/world/quake-1");
        assertThat(kept.publisherDomain()).isEqualTo("reuters.com");
        assertThat(kept.deduplicatedWireCount()).isEqualTo(3);
        assertThat(kept.corroborationCount()).isEqualTo(3);
        assertThat(kept.relatedPublisherDomains()).containsExactlyInAnyOrder("reuters.com", "mirror1.example", "other.example");
    }

    @Test
    @DisplayName("Pure wire-syndicated duplicates never inflate corroboration or trigger false breaking alerts")
    void shouldPreventWireDuplicatesFromTriggeringFalseBreakingAlerts() {
        Instant now = Instant.now();

        CandidateArticle copy1 = makeCandidate(
                "pti-1", "PTI: National rail freight tariff revision notified",
                "https://outlet1.example/rail", "outlet1.example", "BUSINESS_ECONOMY", "IN", null, null,
                now.minus(20, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 82.0, "NORMAL", false, null, null, null, true, "wire-pti-77"
        );
        CandidateArticle copy2 = makeCandidate(
                "pti-2", "PTI: National rail freight tariff revision notified",
                "https://outlet2.example/rail", "outlet2.example", "BUSINESS_ECONOMY", "IN", null, null,
                now.minus(15, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 80.0, "NORMAL", false, null, null, null, true, "wire-pti-77"
        );
        CandidateArticle copy3 = makeCandidate(
                "pti-3", "PTI: National rail freight tariff revision notified",
                "https://outlet3.example/rail", "outlet3.example", "BUSINESS_ECONOMY", "IN", null, null,
                now.minus(10, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 79.0, "NORMAL", false, null, null, null, true, "wire-pti-77"
        );
        CandidateArticle copy4 = makeCandidate(
                "pti-4", "PTI: National rail freight tariff revision notified",
                "https://outlet4.example/rail", "outlet4.example", "BUSINESS_ECONOMY", "IN", null, null,
                now.minus(5, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 78.0, "NORMAL", false, null, null, null, true, "wire-pti-77"
        );

        DiscoveryFilterCriteria criteria = new DiscoveryFilterCriteria(
                null, null, null, null, null, null, null, null,
                "ranked", "top_stories", false, true, null, null
        );

        RankedDiscoveryResult result = engine.evaluateAndRank(
                List.of(copy1, copy2, copy3, copy4), null, criteria, now
        );

        assertThat(result.items()).hasSize(1);
        PersonalizedArticleDto item = result.items().get(0);
        assertThat(item.deduplicatedWireCount()).isEqualTo(4);
        assertThat(item.corroborationCount()).isEqualTo(1);
        assertThat(item.corroborationStrength()).isEqualTo("SINGLE_SOURCE");
        assertThat(item.isBreaking()).isFalse();
        assertThat(item.breakingNewsState()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("Independent multi-publisher velocity promotes breaking and preserves chronological Latest mode")
    void shouldPromoteIndependentVelocityToBreakingWithoutAlteringLatestOrder() {
        Instant now = Instant.now();

        CandidateArticle bbc = makeCandidate(
                "ind-1", "North Sea offshore substation fire forces grid emergency protocol",
                "https://bbc.com/news/substation-fire", "bbc.com", "ENERGY_INFRASTRUCTURE", "GB", null, null,
                now.minus(40, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 92.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle guardian = makeCandidate(
                "ind-2", "North Sea offshore substation fire triggers grid emergency protocol",
                "https://theguardian.com/uk/substation-fire", "theguardian.com", "ENERGY_INFRASTRUCTURE", "GB", null, null,
                now.minus(25, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 89.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle dw = makeCandidate(
                "ind-3", "North Sea offshore substation fire sparks grid emergency response",
                "https://dw.com/en/substation-fire", "dw.com", "ENERGY_INFRASTRUCTURE", "DE", null, null,
                now.minus(12, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 88.0, "NORMAL", false, null, null, null, false, null
        );

        DiscoveryFilterCriteria rankedCriteria = new DiscoveryFilterCriteria(
                null, null, null, null, null, null, null, null,
                "ranked", "top_stories", false, true, null, null
        );

        RankedDiscoveryResult ranked = engine.evaluateAndRank(List.of(bbc, guardian, dw), null, rankedCriteria, now);
        assertThat(ranked.items()).hasSize(1);
        PersonalizedArticleDto top = ranked.items().get(0);
        assertThat(top.corroborationCount()).isEqualTo(3);
        assertThat(top.isBreaking()).isTrue();
        assertThat(top.breakingNewsState()).isEqualTo("BREAKING");

        // Verify Latest mode still zeroes personalization boost and orders strictly newest-first
        CandidateArticle unrelatedNewest = makeCandidate(
                "new-local", "Regional observatory schedules winter eclipse livestream",
                "https://astronomy.example/eclipse", "astronomy.example", "SCIENCE_SPACE", "FR", null, null,
                now.minus(2, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 72.0, "NORMAL", false, null, null, null, false, null
        );
        ValidatedPreferences prefs = validator.validate(List.of("ENERGY"), null, List.of("GB"), null, null);
        DiscoveryFilterCriteria latestCriteria = new DiscoveryFilterCriteria(
                null, null, null, null, null, null, null, null,
                "latest", "latest", true, true, null, null
        );
        RankedDiscoveryResult latest = engine.evaluateAndRank(
                List.of(bbc, guardian, dw, unrelatedNewest), prefs, latestCriteria, now
        );
        assertThat(latest.chronologicalOrderPreserved()).isTrue();
        assertThat(latest.items().get(0).id()).isEqualTo("new-local");
        assertThat(latest.items().get(1).isBreaking()).isTrue();
        assertThat(latest.items().get(0).personalizationBoost()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("Country filter isolates by structured country without leaking foreign articles via body mentions")
    void shouldFilterStrictlyByCountryWithoutForeignSubjectLeak() {
        Instant now = Instant.now();

        CandidateArticle ukArticle = makeCandidate(
                "uk-1", "London financial regulator outlines UK policy affecting United States and India banks",
                "https://bbc.co.uk/uk-banks", "bbc.co.uk", "POLITICS_GOVERNMENT", "GB", "United Kingdom", "London",
                now.minus(30, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 85.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle indiaArticle = makeCandidate(
                "in-1", "New Delhi hosts UK trade delegation and United States tariff talks",
                "https://thehindu.com/in-trade", "thehindu.com", "POLITICS_GOVERNMENT", "IN", "India", "New Delhi",
                now.minus(20, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 85.0, "NORMAL", false, null, null, null, false, null
        );

        DiscoveryFilterCriteria gbCriteria = new DiscoveryFilterCriteria(
                "GB", null, null, null, null, null, null, null,
                "ranked", "top_stories", false, false, null, null
        );
        RankedDiscoveryResult gbResult = engine.evaluateAndRank(List.of(ukArticle, indiaArticle), null, gbCriteria, now);
        assertThat(gbResult.items()).extracting(PersonalizedArticleDto::id).containsExactly("uk-1");

        DiscoveryFilterCriteria inCriteria = new DiscoveryFilterCriteria(
                "IN", null, null, null, null, null, null, null,
                "ranked", "top_stories", false, false, null, null
        );
        RankedDiscoveryResult inResult = engine.evaluateAndRank(List.of(ukArticle, indiaArticle), null, inCriteria, now);
        assertThat(inResult.items()).extracting(PersonalizedArticleDto::id).containsExactly("in-1");

        DiscoveryFilterCriteria usCriteria = new DiscoveryFilterCriteria(
                "US", null, null, null, null, null, null, null,
                "ranked", "top_stories", false, false, null, null
        );
        RankedDiscoveryResult usResult = engine.evaluateAndRank(List.of(ukArticle, indiaArticle), null, usCriteria, now);
        assertThat(usResult.items()).isEmpty();
    }

    @Test
    @DisplayName("Category filter honors canonical primaryCategory and aliases without false-positive keyword fallback")
    void shouldFilterStrictlyByCanonicalAndAliasCategoryWithoutKeywordLeakage() {
        Instant now = Instant.now();

        CandidateArticle businessWithAiText = makeCandidate(
                "biz-1", "AI chip software valuations lift quarterly retail revenues",
                "https://ft.com/biz-ai", "ft.com", "BUSINESS_ECONOMY", "GB", "United Kingdom", "London",
                now.minus(25, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 84.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle pureTech = makeCandidate(
                "tech-1", "Open weights model benchmark published",
                "https://arstechnica.com/model", "arstechnica.com", "TECHNOLOGY_AI", "US", "United States", null,
                now.minus(20, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 84.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle politics = makeCandidate(
                "pol-1", "Parliament clears local governance budget",
                "https://theguardian.com/budget", "theguardian.com", "POLITICS_GOVERNMENT", "GB", "United Kingdom", "London",
                now.minus(15, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 84.0, "NORMAL", false, null, null, null, false, null
        );
        CandidateArticle sports = makeCandidate(
                "spo-1", "League leaders secure away stadium draw",
                "https://bbc.co.uk/sport-draw", "bbc.co.uk", "SPORTS", "GB", "United Kingdom", "Manchester",
                now.minus(10, ChronoUnit.MINUTES), 1, "SINGLE_SOURCE", 84.0, "NORMAL", false, null, null, null, false, null
        );

        List<CandidateArticle> pool = List.of(businessWithAiText, pureTech, politics, sports);

        RankedDiscoveryResult techCanonical = engine.evaluateAndRank(pool, null, new DiscoveryFilterCriteria(
                null, null, null, "TECHNOLOGY_AI", null, null, null, null,
                "ranked", "topics", false, false, null, null
        ), now);
        assertThat(techCanonical.items()).extracting(PersonalizedArticleDto::id).containsExactly("tech-1");

        RankedDiscoveryResult techAlias = engine.evaluateAndRank(pool, null, new DiscoveryFilterCriteria(
                null, null, null, "TECH", null, null, null, null,
                "ranked", "topics", false, false, null, null
        ), now);
        assertThat(techAlias.items()).extracting(PersonalizedArticleDto::id).containsExactly("tech-1");

        RankedDiscoveryResult politicsResult = engine.evaluateAndRank(pool, null, new DiscoveryFilterCriteria(
                "GB", null, null, "POLITICS_GOVERNMENT", null, null, null, null,
                "ranked", "topics", false, false, null, null
        ), now);
        assertThat(politicsResult.items()).extracting(PersonalizedArticleDto::id).containsExactly("pol-1");

        RankedDiscoveryResult sportsResult = engine.evaluateAndRank(pool, null, new DiscoveryFilterCriteria(
                "GB", null, null, "SPORTS", null, null, null, null,
                "ranked", "topics", false, false, null, null
        ), now);
        assertThat(sportsResult.items()).extracting(PersonalizedArticleDto::id).containsExactly("spo-1");

        RankedDiscoveryResult allResult = engine.evaluateAndRank(pool, null, new DiscoveryFilterCriteria(
                null, null, null, "ALL", null, null, null, null,
                "ranked", "top_stories", false, false, null, null
        ), now);
        assertThat(allResult.items()).hasSize(4);
    }
}
