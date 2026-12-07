package com.earthpulse.api.discovery.service;

import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator.ValidatedPreferences;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.NewsTopicCategory;
import com.earthpulse.api.processing.model.ProcessingCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PersonalizedPreferenceValidatorTest {

    private PersonalizedPreferenceValidator validator;

    @BeforeEach
    void setUp() {
        validator = new PersonalizedPreferenceValidator(new CountryRegistry());
    }

    @Test
    @DisplayName("Validates Phase 13E interests, Phase 13M categories, and geographic locations")
    void shouldValidateValidPreferences() {
        ValidatedPreferences prefs = validator.validate(
                List.of("tech", "FINANCE", "SCIENCE"),
                List.of("ENERGY_INFRASTRUCTURE", "education"),
                List.of("India", "us"),
                List.of("Karnataka", "California"),
                List.of("Bengaluru", "San Francisco")
        );

        assertThat(prefs.interests()).containsExactlyInAnyOrder(
                NewsTopicCategory.TECH, NewsTopicCategory.FINANCE, NewsTopicCategory.SCIENCE
        );
        assertThat(prefs.categories()).containsExactlyInAnyOrder(
                ProcessingCategory.ENERGY_INFRASTRUCTURE, ProcessingCategory.EDUCATION
        );
        assertThat(prefs.countryCodes()).containsExactlyInAnyOrder("IN", "US");
        assertThat(prefs.regions()).containsExactlyInAnyOrder("Karnataka", "California");
        assertThat(prefs.cities()).containsExactlyInAnyOrder("Bengaluru", "San Francisco");
        assertThat(prefs.warnings()).isEmpty();
        assertThat(prefs.hasAnyPreferences()).isTrue();
    }

    @Test
    @DisplayName("Bridges compatible tokens and strips invalid or malicious preference entries gracefully")
    void shouldHandleInvalidAndMixedTokensGracefully() {
        ValidatedPreferences prefs = validator.validate(
                List.of("TECH", "ALL", "UNKNOWN_TOPIC", "ENERGY_INFRASTRUCTURE"),
                List.of("DISASTER", "NOT_A_CAT"),
                List.of("INVALID_LAND", "<script>alert(1)</script>"),
                List.of("Tamil Nadu", "<img src=x>"),
                List.of("Chennai", "   ")
        );

        assertThat(prefs.interests()).containsExactly(NewsTopicCategory.TECH);
        assertThat(prefs.categories()).containsExactlyInAnyOrder(
                ProcessingCategory.ENERGY_INFRASTRUCTURE,
                ProcessingCategory.DISASTERS_ACCIDENTS
        );
        assertThat(prefs.countryCodes()).isEmpty();
        assertThat(prefs.regions()).containsExactly("Tamil Nadu");
        assertThat(prefs.cities()).containsExactly("Chennai");
        assertThat(prefs.warnings()).isNotEmpty();
    }

    @Test
    @DisplayName("Truncates oversized preference lists and handles null or empty inputs safely")
    void shouldTruncateOversizedAndHandleEmptyInputs() {
        ValidatedPreferences empty = validator.validate(null, null, null, null, null);
        assertThat(empty.hasAnyPreferences()).isFalse();
        assertThat(empty.warnings()).isEmpty();

        List<String> tooManyCities = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tooManyCities.add("City-" + i);
        }
        ValidatedPreferences truncated = validator.validate(null, null, null, null, tooManyCities);
        assertThat(truncated.cities()).hasSize(25);
        assertThat(truncated.warnings()).anyMatch(w -> w.contains("truncated"));
    }
}
