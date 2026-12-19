package com.earthpulse.api.cricket;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in manual smoke test. It is skipped unless {@code CRICKET_SMOKE_TEST=true}
 * is explicitly set, so the normal test suite never consumes provider quota.
 */
@EnabledIfEnvironmentVariable(named = "CRICKET_SMOKE_TEST", matches = "true")
class CricketProviderSmokeTest {

    @Test
    @DisplayName("Manual smoke: Big Balls live scores endpoint")
    void bigBallsSmoke() {
        String key = System.getenv("BIGBALLS_API_KEY");
        assumeTrue(key != null && !key.isBlank(), "BIGBALLS_API_KEY is not configured");

        CricketProviderProperties properties = new CricketProviderProperties();
        properties.setBigBallsApiKey(key);
        properties.setBigBallsBaseUrl("https://api.bigballsdata.com");
        properties.setConnectTimeoutMs(5000);
        properties.setReadTimeoutMs(15000);
        properties.setMaxConcurrentRequests(1);

        BigBallsCricketClient client = new BigBallsCricketClient(properties, new ObjectMapper());
        assertThat(client.fetchLiveScores(5)).isNotNull();
    }

    @Test
    @DisplayName("Manual smoke: Highlightly league catalogue endpoint")
    void highlightlySmoke() {
        String key = System.getenv("HIGHLIGHTLY_API_KEY");
        assumeTrue(key != null && !key.isBlank(), "HIGHLIGHTLY_API_KEY is not configured");

        CricketProviderProperties properties = new CricketProviderProperties();
        properties.setHighlightlyApiKey(key);
        properties.setHighlightlyBaseUrl("https://cricket.highlightly.net");
        properties.setConnectTimeoutMs(5000);
        properties.setReadTimeoutMs(20000);
        properties.setMaxConcurrentRequests(1);

        HighlightlyCricketClient client = new HighlightlyCricketClient(properties, new ObjectMapper());
        assertThat(client.fetchLeagues(5, 0)).isNotNull();
    }
}
