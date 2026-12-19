package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.config.CricketProviderProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CricketProviderPropertiesTest {

    @Test
    @DisplayName("Missing Big Balls key yields a clear configuration error naming the env var")
    void missingBigBallsKeyIsClear() {
        CricketProviderProperties properties = new CricketProviderProperties();

        assertThat(properties.isBigBallsApiKeyConfigured()).isFalse();
        assertThatThrownBy(properties::requireBigBallsApiKey)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BIGBALLS_API_KEY");
    }

    @Test
    @DisplayName("Missing Highlightly key yields a clear configuration error naming the env var")
    void missingHighlightlyKeyIsClear() {
        CricketProviderProperties properties = new CricketProviderProperties();

        assertThat(properties.isHighlightlyApiKeyConfigured()).isFalse();
        assertThatThrownBy(properties::requireHighlightlyApiKey)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HIGHLIGHTLY_API_KEY");
    }

    @Test
    @DisplayName("Configured keys are returned and blank keys are rejected")
    void configuredKeysAreReturned() {
        CricketProviderProperties properties = new CricketProviderProperties();
        properties.setBigBallsApiKey("bb-test");
        properties.setHighlightlyApiKey("hl-test");

        assertThat(properties.isBigBallsApiKeyConfigured()).isTrue();
        assertThat(properties.requireBigBallsApiKey()).isEqualTo("bb-test");
        assertThat(properties.requireHighlightlyApiKey()).isEqualTo("hl-test");

        properties.setBigBallsApiKey("   ");
        assertThat(properties.isBigBallsApiKeyConfigured()).isFalse();
    }
}
