package com.earthpulse.api.news.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CountryRegistryTest {

    private CountryRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new CountryRegistry();
    }

    @Test
    @DisplayName("Resolves supported countries by ISO-2 code case-insensitively")
    void shouldResolveByCode() {
        Optional<CountryRegistry.CountryDefinition> inOpt = registry.resolve("IN");
        assertThat(inOpt).isPresent();
        assertThat(inOpt.get().name()).isEqualTo("India");
        assertThat(inOpt.get().gdeltCode()).isEqualTo("IN");

        Optional<CountryRegistry.CountryDefinition> usOpt = registry.resolve("us");
        assertThat(usOpt).isPresent();
        assertThat(usOpt.get().name()).isEqualTo("United States");
        assertThat(usOpt.get().gdeltCode()).isEqualTo("US");

        Optional<CountryRegistry.CountryDefinition> jpOpt = registry.resolve("Jp");
        assertThat(jpOpt).isPresent();
        assertThat(jpOpt.get().name()).isEqualTo("Japan");
        assertThat(jpOpt.get().gdeltCode()).isEqualTo("JA");
    }

    @Test
    @DisplayName("Resolves supported countries by full human-readable name")
    void shouldResolveByName() {
        Optional<CountryRegistry.CountryDefinition> ukOpt = registry.resolve("United Kingdom");
        assertThat(ukOpt).isPresent();
        assertThat(ukOpt.get().code()).isEqualTo("GB");
        assertThat(ukOpt.get().gdeltCode()).isEqualTo("UK");

        Optional<CountryRegistry.CountryDefinition> deOpt = registry.resolve("germany");
        assertThat(deOpt).isPresent();
        assertThat(deOpt.get().code()).isEqualTo("DE");
        assertThat(deOpt.get().gdeltCode()).isEqualTo("GM");
    }

    @Test
    @DisplayName("Resolves common country aliases (UK -> GB, USA -> US)")
    void shouldResolveCommonAliases() {
        assertThat(registry.resolve("UK")).isPresent();
        assertThat(registry.resolve("UK").get().code()).isEqualTo("GB");

        assertThat(registry.resolve("USA")).isPresent();
        assertThat(registry.resolve("USA").get().code()).isEqualTo("US");
    }

    @Test
    @DisplayName("Rejects null, blank, and unrecognized country inputs")
    void shouldRejectInvalidCountries() {
        assertThat(registry.resolve(null)).isEmpty();
        assertThat(registry.resolve("")).isEmpty();
        assertThat(registry.resolve("   ")).isEmpty();
        assertThat(registry.resolve("Atlantis")).isEmpty();
        assertThat(registry.resolve("ZZ")).isEmpty();
        assertThat(registry.isValidCountry("Atlantis")).isFalse();
    }

    @Test
    @DisplayName("Builds valid GDELT clause containing both publisher and geographic subject signals")
    void shouldBuildGdeltClause() {
        CountryRegistry.CountryDefinition india = registry.resolve("IN").orElseThrow();
        String clause = india.buildGdeltClause();

        assertThat(clause).startsWith("(");
        assertThat(clause).endsWith(")");
        assertThat(clause).contains("sourcecountry:IN");
        assertThat(clause).contains("India");
        assertThat(clause).contains("Indian");
        assertThat(clause).contains("\"New Delhi\"");
    }

    @Test
    @DisplayName("Differentiates publisher country from geographic subject of a story")
    void shouldDifferentiatePublisherFromSubject() {
        CountryRegistry.CountryDefinition india = registry.resolve("IN").orElseThrow();

        // 1. Domestic publisher covering domestic event
        assertThat(registry.isPublisherCountryMatch("IN", india)).isTrue();
        assertThat(registry.isSubjectCountryMatch("ISRO launches new weather satellite from Sriharikota, India", india)).isTrue();

        // 2. Domestic publisher covering foreign event (publisher match only)
        assertThat(registry.isPublisherCountryMatch("IN", india)).isTrue();
        assertThat(registry.isSubjectCountryMatch("US Federal Reserve cuts benchmark interest rate in Washington", india)).isFalse();

        // 3. Foreign publisher covering Indian event (subject match only)
        assertThat(registry.isPublisherCountryMatch("US", india)).isFalse();
        assertThat(registry.isSubjectCountryMatch("Reuters: Severe heatwave impacts agricultural yields across northern India", india)).isTrue();
    }
}
