package com.earthpulse.api.news.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NewsTopicCategoryTest {

    @Test
    @DisplayName("Parses all supported topic categories case-insensitively")
    void shouldParseSupportedCategories() {
        assertThat(NewsTopicCategory.fromString("politics")).isEqualTo(NewsTopicCategory.POLITICS);
        assertThat(NewsTopicCategory.fromString("FINANCE")).isEqualTo(NewsTopicCategory.FINANCE);
        assertThat(NewsTopicCategory.fromString("Economy")).isEqualTo(NewsTopicCategory.ECONOMY);
        assertThat(NewsTopicCategory.fromString("tech")).isEqualTo(NewsTopicCategory.TECH);
        assertThat(NewsTopicCategory.fromString("GEOPOLITICS")).isEqualTo(NewsTopicCategory.GEOPOLITICS);
        assertThat(NewsTopicCategory.fromString("disaster")).isEqualTo(NewsTopicCategory.DISASTER);
        assertThat(NewsTopicCategory.fromString("environment")).isEqualTo(NewsTopicCategory.ENVIRONMENT);
        assertThat(NewsTopicCategory.fromString("science")).isEqualTo(NewsTopicCategory.SCIENCE);
        assertThat(NewsTopicCategory.fromString("health")).isEqualTo(NewsTopicCategory.HEALTH);
        assertThat(NewsTopicCategory.fromString("ALL")).isEqualTo(NewsTopicCategory.ALL);
    }

    @Test
    @DisplayName("Safely defaults unknown, blank, or null inputs to ALL")
    void shouldDefaultUnknownToAll() {
        assertThat(NewsTopicCategory.fromString(null)).isEqualTo(NewsTopicCategory.ALL);
        assertThat(NewsTopicCategory.fromString("")).isEqualTo(NewsTopicCategory.ALL);
        assertThat(NewsTopicCategory.fromString("UNKNOWN_TOPIC")).isEqualTo(NewsTopicCategory.ALL);
        assertThat(NewsTopicCategory.fromString("celebrity")).isEqualTo(NewsTopicCategory.ALL);
    }

    @Test
    @DisplayName("Generates non-contradictory, parenthesized GDELT clauses for all non-ALL topics")
    void shouldGenerateValidGdeltClauses() {
        for (NewsTopicCategory cat : NewsTopicCategory.values()) {
            if (cat == NewsTopicCategory.ALL) {
                assertThat(cat.getGdeltClause()).isNull();
            } else {
                assertThat(cat.getGdeltClause()).isNotNull();
                assertThat(cat.getGdeltClause()).startsWith("(");
                assertThat(cat.getGdeltClause()).endsWith(")");
                assertThat(cat.getGdeltClause()).contains("OR");
            }
        }
    }

    @Test
    @DisplayName("Matches category keywords in article headlines")
    void shouldMatchCategoryKeywords() {
        assertThat(NewsTopicCategory.TECH.matchesHeadline("Nvidia unveils next-generation AI chipmaker architecture")).isTrue();
        assertThat(NewsTopicCategory.TECH.matchesHeadline("Local bakery wins artisan bread award")).isFalse();

        assertThat(NewsTopicCategory.FINANCE.matchesHeadline("Federal Reserve signals potential interest rates reduction")).isTrue();
        assertThat(NewsTopicCategory.POLITICS.matchesHeadline("Parliament passes landmark electoral legislation")).isTrue();
        assertThat(NewsTopicCategory.SCIENCE.matchesHeadline("NASA telescope captures rare deep space exoplanet transit")).isTrue();
    }
}
