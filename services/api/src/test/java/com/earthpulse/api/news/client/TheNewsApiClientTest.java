package com.earthpulse.api.news.client;

import com.earthpulse.api.news.TheNewsApiProperties;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.CountryRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class TheNewsApiClientTest {

    private TheNewsApiProperties properties;
    private ObjectMapper objectMapper;
    private CountryRegistry countryRegistry;
    private TheNewsApiClient client;

    @BeforeEach
    void setUp() {
        properties = new TheNewsApiProperties();
        objectMapper = new ObjectMapper();
        countryRegistry = new CountryRegistry();
        RestClient restClient = mock(RestClient.class);
        client = new TheNewsApiClient(properties, restClient, objectMapper, countryRegistry);
    }

    @Test
    @DisplayName("Provider ID is 'thenewsapi'")
    void shouldReturnCorrectProviderId() {
        assertThat(client.getProviderId()).isEqualTo("thenewsapi");
    }

    @Test
    @DisplayName("Inactive when API key is blank or unconfigured")
    void shouldBeUnavailableWhenApiKeyBlank() {
        properties.setApiKey("");
        properties.setEnabled(true);
        assertThat(client.isAvailable()).isFalse();

        properties.setApiKey(null);
        assertThat(client.isAvailable()).isFalse();
    }

    @Test
    @DisplayName("Inactive when disabled in configuration")
    void shouldBeUnavailableWhenDisabled() {
        properties.setApiKey("test-token-123");
        properties.setEnabled(false);
        assertThat(client.isAvailable()).isFalse();
    }

    @Test
    @DisplayName("Available when enabled, configured with key, and not in cooldown")
    void shouldBeAvailableWhenProperlyConfigured() {
        properties.setApiKey("valid-test-token");
        properties.setEnabled(true);
        client.resetCooldown();
        assertThat(client.isAvailable()).isTrue();
    }

    @Test
    @DisplayName("Unavailable during active cooldown")
    void shouldBeUnavailableDuringActiveCooldown() {
        properties.setApiKey("valid-test-token");
        properties.setEnabled(true);
        client.setCooldownUntilMs(System.currentTimeMillis() + 30000);
        assertThat(client.isAvailable()).isFalse();
    }

    @Test
    @DisplayName("Parses authentic TheNewsAPI JSON response payload with deduplication")
    void shouldParseTheNewsApiResponseSuccessfully() {
        String json = """
                {
                  "meta": {
                    "found": 2,
                    "returned": 2,
                    "limit": 10,
                    "page": 1
                  },
                  "data": [
                    {
                      "uuid": "4f9d0c81-8173-45f8-b39d-72fbbfb3d679",
                      "title": "Global climate summit reaches consensus on renewable energy targets",
                      "description": "Delegates from 190 countries agree on ambitious carbon reduction milestones.",
                      "snippet": "Agreement finalized in Geneva after 4 days of negotiations.",
                      "url": "https://www.reuters.com/business/environment/climate-summit-agreement-2026-11-04/",
                      "image_url": "https://www.reuters.com/resizer/climate.jpg",
                      "language": "en",
                      "published_at": "2026-11-04T14:30:00.000000Z",
                      "source": "reuters.com",
                      "categories": ["science", "business"],
                      "locale": "us"
                    },
                    {
                      "uuid": "duplicate-url-item",
                      "title": "Duplicate Reuters story with trailing slash",
                      "url": "https://www.reuters.com/business/environment/climate-summit-agreement-2026-11-04/",
                      "source": "reuters.com",
                      "published_at": "2026-11-04T14:30:00.000000Z"
                    },
                    {
                      "uuid": "5e1a2b3c-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
                      "title": "Indian space agency unveils next lunar rover architecture",
                      "description": "ISRO announces collaborative mission roadmap for polar exploration.",
                      "url": "https://www.thehindu.com/sci-tech/science/isro-lunar-rover-architecture/article123.ece",
                      "image_url": "https://www.thehindu.com/images/rover.jpg",
                      "language": "en",
                      "published_at": "2026-11-04T11:15:00.000000Z",
                      "source": "thehindu.com",
                      "categories": ["science"],
                      "locale": "in"
                    }
                  ]
                }
                """;

        NewsResponse response = client.parseTheNewsApiResponse(json, null, "global", "SCIENCE", null);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.provider()).isEqualTo("thenewsapi");
        assertThat(response.attribution()).isEqualTo(TheNewsApiClient.DEFAULT_ATTRIBUTION);
        assertThat(response.attributionUrl()).isEqualTo(TheNewsApiClient.DEFAULT_ATTRIBUTION_URL);
        assertThat(response.totalCount()).isEqualTo(2); // Duplicate omitted
        assertThat(response.articles()).hasSize(2);

        NewsArticleDto art1 = response.articles().get(0);
        assertThat(art1.provider()).isEqualTo("thenewsapi");
        assertThat(art1.title()).isEqualTo("Global climate summit reaches consensus on renewable energy targets");
        assertThat(art1.domain()).isEqualTo("reuters.com");
        assertThat(art1.url()).isEqualTo("https://www.reuters.com/business/environment/climate-summit-agreement-2026-11-04");
        assertThat(art1.sourceCountry()).isEqualTo("US");
        assertThat(art1.publishedAt()).isEqualTo(Instant.parse("2026-11-04T14:30:00Z"));
        assertThat(art1.socialImage()).isEqualTo("https://www.reuters.com/resizer/climate.jpg");

        NewsArticleDto art2 = response.articles().get(1);
        assertThat(art2.provider()).isEqualTo("thenewsapi");
        assertThat(art2.title()).isEqualTo("Indian space agency unveils next lunar rover architecture");
        assertThat(art2.domain()).isEqualTo("thehindu.com");
        assertThat(art2.sourceCountry()).isEqualTo("IN");
    }

    @Test
    @DisplayName("Handles empty data array defensively returning EMPTY status")
    void shouldHandleEmptyDataArray() {
        String json = """
                {
                  "meta": { "found": 0, "returned": 0 },
                  "data": []
                }
                """;

        NewsResponse response = client.parseTheNewsApiResponse(json, "IN", "india", "TECH", null);
        assertThat(response.status()).isEqualTo("EMPTY");
        assertThat(response.articles()).isEmpty();
        assertThat(response.provider()).isEqualTo("thenewsapi");
    }

    @Test
    @DisplayName("Parses error payload and activates cooldown on 429 quota exceed")
    void shouldHandleErrorPayloadWithRateLimit() {
        String json = """
                {
                  "error": {
                    "code": 429,
                    "message": "Usage limit reached for today. Upgrade plan or retry tomorrow."
                  }
                }
                """;

        NewsResponse response = client.parseTheNewsApiResponse(json, null, "global", "ALL", null);
        assertThat(response.status()).isEqualTo("RATE_LIMITED");
        assertThat(response.provider()).isEqualTo("thenewsapi");
        assertThat(client.getCooldownRemainingMs()).isGreaterThan(0);
        assertThat(client.getCooldownReason()).isEqualTo("RATE_LIMITED");
    }

    @Test
    @DisplayName("Handles corrupt or non-JSON payloads safely")
    void shouldHandleNonJsonPayloadSafely() {
        NewsResponse empty = client.parseTheNewsApiResponse("", null, "global", "ALL", null);
        assertThat(empty.status()).isEqualTo("EMPTY");

        NewsResponse invalid = client.parseTheNewsApiResponse("<html>502 Bad Gateway</html>", null, "global", "ALL", null);
        assertThat(invalid.status()).isEqualTo("INVALID_PAYLOAD");
    }
}
