package com.earthpulse.api.news.service;

import com.earthpulse.api.news.dto.NewsArticleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GeographicRelevanceEngineTest {

    private GeographicRelevanceEngine engine;
    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    @BeforeEach
    void setUp() {
        engine = new GeographicRelevanceEngine();
    }

    private NewsArticleDto createArticle(String id, String title) {
        return new NewsArticleDto(
                id,
                title,
                "https://example.com/news/" + id,
                null,
                "example.com",
                "20261101T120000Z",
                NOW,
                null,
                "English",
                "India",
                "ALL",
                null,
                null,
                null
        );
    }

    @Test
    @DisplayName("1. Classifies article as LOCAL when city name and civic indicators match headline")
    void shouldClassifyAsLocalWhenCivicIndicatorsPresent() {
        NewsArticleDto article = createArticle("art-1", "Bengaluru water crisis: BWSSB imposes penalties for washing cars");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Bengaluru", "Karnataka", "India", "IN"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.LOCAL);
        assertThat(result.score()).isGreaterThanOrEqualTo(0.90);
        assertThat(result.explanation()).contains("Local Coverage");
        assertThat(result.explanation()).contains("civic affairs");
        assertThat(result.matchedSignals()).anyMatch(s -> s.contains("CITY_MENTION"));
        assertThat(result.matchedSignals()).anyMatch(s -> s.contains("LOCAL_CIVIC_LOCUS"));
    }

    @Test
    @DisplayName("2. Classifies article as LOCAL when known alias (e.g. Bangalore for Bengaluru) matches")
    void shouldRecognizeCityAliasesAsLocal() {
        NewsArticleDto article = createArticle("art-2", "Bangalore metro line extension achieves record ridership in first month");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Bengaluru", "Karnataka", "India", "IN"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.LOCAL);
        assertThat(result.score()).isGreaterThanOrEqualTo(0.85);
        assertThat(result.explanation()).contains("Bangalore");
    }

    @Test
    @DisplayName("3. Classifies article as REGIONAL when state is in headline without city")
    void shouldClassifyAsRegionalWhenStateContextMatches() {
        NewsArticleDto article = createArticle("art-3", "Karnataka cabinet approves new industrial policy for tier-2 districts");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Bengaluru", "Karnataka", "India", "IN"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.REGIONAL);
        assertThat(result.score()).isBetween(0.60, 0.75);
        assertThat(result.explanation()).contains("Regional Context");
        assertThat(result.explanation()).contains("Karnataka");
    }

    @Test
    @DisplayName("4. Classifies multi-city national roundups as NATIONAL, avoiding false LOCAL assignment")
    void shouldClassifyMultiCityRoundupAsNational() {
        NewsArticleDto article = createArticle(
                "art-4",
                "Severe heatwave sweeps across Delhi, Mumbai, Bengaluru, and Chennai as temperatures cross 42C"
        );

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Bengaluru", "Karnataka", "India", "IN"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.NATIONAL);
        assertThat(result.explanation()).contains("National News");
        assertThat(result.explanation()).contains("multi-city");
        assertThat(result.matchedSignals()).anyMatch(s -> s.contains("MULTI_CITY_ROUNDUP"));
    }

    @Test
    @DisplayName("5. Classifies dateline reports of national policy as NATIONAL")
    void shouldClassifyDatelineNationalNewsAsNational() {
        NewsArticleDto article = createArticle(
                "art-5",
                "BENGALURU: Prime Minister announces nationwide infrastructure package in address"
        );

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Bengaluru", "Karnataka", "India", "IN"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.NATIONAL);
        assertThat(result.explanation()).contains("reporting dateline");
        assertThat(result.matchedSignals()).anyMatch(s -> s.contains("DATELINE_NATIONAL_OVERRIDE"));
    }

    @Test
    @DisplayName("6. Rejects ambiguous city name (Springfield) as UNCERTAIN without state corroboration")
    void shouldFlagAmbiguousCityWithoutRegionAsUncertain() {
        NewsArticleDto article = createArticle("art-6", "Mayor announces plans to renovate downtown historic square in Springfield");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Springfield", "Illinois", "United States", "US"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.UNCERTAIN);
        assertThat(result.explanation()).contains("ambiguous location name");
        assertThat(result.matchedSignals()).contains("AMBIGUOUS_CITY_NAME");
    }

    @Test
    @DisplayName("7. Accepts ambiguous city name as LOCAL when state corroboration is present")
    void shouldAcceptAmbiguousCityWithRegionCorroboration() {
        NewsArticleDto article = createArticle("art-7", "Springfield, Illinois police department receives new emergency vehicles");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Springfield", "Illinois", "United States", "US"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.LOCAL);
        assertThat(result.explanation()).contains("Springfield");
    }

    @Test
    @DisplayName("8. Flags conflicting geographic context (Paris, Texas vs Paris, France) as UNCERTAIN")
    void shouldFlagConflictingGeographyAsUncertain() {
        NewsArticleDto article = createArticle("art-8", "French President Macron welcomes world leaders to Paris summit near Eiffel Tower");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Paris", "Texas", "United States", "US"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.UNCERTAIN);
        assertThat(result.explanation()).contains("conflicting region/country");
        assertThat(result.matchedSignals()).contains("CONFLICTING_GEOGRAPHY");
    }

    @Test
    @DisplayName("9. Flags conflicting state context (Springfield, Illinois vs Massachusetts) as UNCERTAIN")
    void shouldFlagConflictingStateContextAsUncertain() {
        NewsArticleDto article = createArticle("art-9", "Springfield, Massachusetts schools announce early closure due to winter storm");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Springfield", "Illinois", "United States", "US"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.UNCERTAIN);
        assertThat(result.explanation()).contains("conflicting region/country");
    }

    @Test
    @DisplayName("10. Classifies articles without location connection as UNCERTAIN")
    void shouldHandleArticlesWithInsufficientEvidence() {
        NewsArticleDto article = createArticle("art-10", "Global tech summit opens with keynote on artificial intelligence advances");

        GeographicRelevanceEngine.RelevanceResult result = engine.evaluateRelevance(
                article, "Bengaluru", "Karnataka", "India", "IN"
        );

        assertThat(result.tier()).isEqualTo(GeographicRelevanceEngine.RelevanceTier.UNCERTAIN);
        assertThat(result.explanation()).contains("Insufficient geographic evidence");
    }

    @Test
    @DisplayName("11. Verifies alias resolution for major global and Indian cities")
    void shouldResolveCityAliasesCorrectly() {
        List<String> blrAliases = engine.getAliases("Bengaluru");
        assertThat(blrAliases).contains("bengaluru", "bangalore");

        List<String> delhiAliases = engine.getAliases("Delhi");
        assertThat(delhiAliases).contains("delhi", "new delhi", "ncr");

        List<String> mumbaiAliases = engine.getAliases("Mumbai");
        assertThat(mumbaiAliases).contains("mumbai", "bombay");

        List<String> kyivAliases = engine.getAliases("Kyiv");
        assertThat(kyivAliases).contains("kyiv", "kiev");

        List<String> unknown = engine.getAliases("Oslo");
        assertThat(unknown).containsExactly("oslo");
    }
}
