package com.earthpulse.api.events;

import com.earthpulse.api.events.dto.ViewportQueryRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CoordinateValidationTest {

    @Test
    @DisplayName("Valid normal viewport does not report antimeridian crossing")
    void shouldRecognizeNormalViewport() {
        ViewportQueryRequest request = new ViewportQueryRequest(-10.0, 30.0, 40.0, 60.0, 4, 50, null);
        assertThat(request.crossesAntimeridian()).isFalse();
        assertThat(request.limit()).isEqualTo(50);
    }

    @Test
    @DisplayName("Viewport where west > east reports antimeridian crossing")
    void shouldRecognizeAntimeridianCrossing() {
        // e.g. spanning from 170°E to -160°W across Date Line
        ViewportQueryRequest request = new ViewportQueryRequest(170.0, -20.0, -160.0, 20.0, 3, 100, null);
        assertThat(request.crossesAntimeridian()).isTrue();
    }

    @Test
    @DisplayName("Rejects inverted latitude bounds where south > north")
    void shouldRejectInvertedLatitudeBounds() {
        assertThatThrownBy(() -> new ViewportQueryRequest(10.0, 50.0, 20.0, 30.0, 5, 20, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("south (50.0000) cannot be greater than north (30.0000)");
    }

    @ParameterizedTest
    @CsvSource({
            "disaster, DISASTER",
            "DISASTER, DISASTER",
            "weather, WEATHER",
            "space, SPACE",
            "transport, TRANSPORT",
            "security, SECURITY"
    })
    @DisplayName("Parses supported categories case-insensitively")
    void shouldParseCategoriesCaseInsensitively(String input, EventCategory expected) {
        assertThat(EventCategory.fromKey(input)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Throws descriptive exception on invalid category")
    void shouldRejectInvalidCategory() {
        assertThatThrownBy(() -> EventCategory.fromKey("unsupported_category"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown event category");
    }
}
