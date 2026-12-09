package com.earthpulse.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WebConfigTest {

    @Test
    @DisplayName("Configured CORS origins always include the production Vercel frontend")
    void mergesConfiguredOriginsWithFirstPartyFrontend() {
        String[] origins = WebConfig.mergeOrigins("https://custom.example.com");

        assertThat(origins).contains(
                "https://earthpulse-amber.vercel.app",
                "https://*.vercel.app",
                "http://localhost:3000",
                "https://custom.example.com"
        );
    }

    @Test
    @DisplayName("Duplicate origins are removed while preserving order")
    void removesDuplicateOrigins() {
        String[] origins = WebConfig.mergeOrigins("http://localhost:3000,https://extra.example.com");

        assertThat(origins).containsOnlyOnce("http://localhost:3000");
        assertThat(origins).contains("https://extra.example.com");
    }
}
