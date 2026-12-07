package com.earthpulse.api.news.client;

import com.earthpulse.api.news.GdeltNewsProperties;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GdeltNewsClientTest {

    private GdeltNewsProperties properties;
    private ObjectMapper objectMapper;
    private GdeltNewsClient client;

    @BeforeEach
    void setUp() {
        properties = new GdeltNewsProperties();
        objectMapper = new ObjectMapper();
        RestClient restClient = mock(RestClient.class);
        client = new GdeltNewsClient(properties, restClient, objectMapper);
    }

    @Test
    @DisplayName("Builds valid query syntax for India and Environmental topic")
    void shouldBuildIndiaEnvironmentalQuery() {
        String query = client.buildGdeltQuery("india", "ENVIRONMENT", null);
        assertThat(query).contains("sourcecountry:IN");
        assertThat(query).contains("climate OR environment");
    }

    @Test
    @DisplayName("Builds valid query syntax for India without topic or keyword")
    void shouldBuildIndiaAllQuery() {
        String query = client.buildGdeltQuery("india", "ALL", null);
        assertThat(query).isEqualTo("sourcecountry:IN");
    }

    @Test
    @DisplayName("Builds valid query syntax for Global topics")
    void shouldBuildGlobalTopicQueries() {
        assertThat(client.buildGdeltQuery("global", "DISASTER", null))
                .contains("earthquake OR tsunami OR cyclone");
        assertThat(client.buildGdeltQuery("global", "GEOPOLITICS", null))
                .contains("geopolitics OR diplomacy OR treaty");
        assertThat(client.buildGdeltQuery("global", "ECONOMY", null))
                .contains("economy OR inflation OR trade");
        assertThat(client.buildGdeltQuery("global", "TECH", null))
                .contains("artificial intelligence");
        assertThat(client.buildGdeltQuery("global", "HEALTH", null))
                .contains("health OR pandemic OR epidemic");
    }

    @Test
    @DisplayName("Builds valid query syntax for user keyword search with sanitization")
    void shouldBuildSanitizedUserQuery() {
        String query = client.buildGdeltQuery("global", "DISASTER", "cyclone alert!@#");
        assertThat(query).contains("earthquake OR tsunami OR cyclone");
        assertThat(query).contains("(cyclone alert)");
        assertThat(query).doesNotContain("!@#");
    }

    @Test
    @DisplayName("Builds default broad query when no filters or keywords are provided")
    void shouldBuildDefaultQueryWhenFiltersEmpty() {
        String query = client.buildGdeltQuery("global", "ALL", null);
        assertThat(query).isEqualTo("world");
    }

    @Test
    @DisplayName("Parses authentic GDELT DOC 2.0 articles payload with deduplication")
    void shouldParseGdeltArticlesSuccessfully() {
        String json = """
                {
                  "articles": [
                    {
                      "url": "https://www.thehindu.com/news/national/monsoon-heavy-rainfall-alert/article12345.ece",
                      "url_mobile": "https://m.thehindu.com/news/national/monsoon-heavy-rainfall-alert/article12345.ece",
                      "title": "IMD issues red alert for heavy rain across coastal districts",
                      "seendate": "20261101T063000Z",
                      "socialimage": "https://www.thehindu.com/images/monsoon.jpg",
                      "domain": "thehindu.com",
                      "language": "English",
                      "sourcecountry": "India"
                    },
                    {
                      "url": "https://www.thehindu.com/news/national/monsoon-heavy-rainfall-alert/article12345.ece/",
                      "title": "Duplicate article URL with trailing slash",
                      "seendate": "20261101T063000Z",
                      "domain": "thehindu.com"
                    },
                    {
                      "url": "https://timesofindia.indiatimes.com/city/delhi/air-quality-severe/articleshow/98765.cms",
                      "title": "Air quality in Delhi dips to severe category as stubble burning surges",
                      "seendate": "20261101T070000Z",
                      "domain": "indiatimes.com",
                      "language": "English",
                      "sourcecountry": "India"
                    }
                  ]
                }
                """;

        NewsResponse response = client.parseNewsResponse(json, "india", "ENVIRONMENT", null);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.region()).isEqualTo("india");
        assertThat(response.topic()).isEqualTo("ENVIRONMENT");
        assertThat(response.totalCount()).isEqualTo(2); // Deduplicated from 3 via normalized URL
        assertThat(response.articles()).hasSize(2);

        NewsArticleDto first = response.articles().get(0);
        assertThat(first.title()).contains("IMD issues red alert");
        assertThat(first.domain()).isEqualTo("thehindu.com");
        assertThat(first.id()).startsWith("news-");
        assertThat(first.sourceCountry()).isEqualTo("India");
        assertThat(first.publishedAt()).isNotNull();

        // Enforce data veracity: coordinates must be null without verified geocoding
        assertThat(first.latitude()).isNull();
        assertThat(first.longitude()).isNull();
    }

    @Test
    @DisplayName("Skips articles with missing headlines or invalid URLs")
    void shouldSkipArticlesWithInvalidFields() {
        String json = """
                {
                  "articles": [
                    {
                      "url": "javascript:alert(1)",
                      "title": "XSS attack test",
                      "domain": "evil.com"
                    },
                    {
                      "url": "ftp://files.example.com/file.pdf",
                      "title": "FTP link",
                      "domain": "files.example.com"
                    },
                    {
                      "url": "https://valid.com/news/story",
                      "title": "   ",
                      "domain": "valid.com"
                    },
                    {
                      "url": "https://valid.com/news/story-2",
                      "title": "Valid News Article",
                      "domain": ""
                    }
                  ]
                }
                """;

        NewsResponse response = client.parseNewsResponse(json, "global", "ALL", null);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.articles()).hasSize(1);
        NewsArticleDto valid = response.articles().get(0);
        assertThat(valid.title()).isEqualTo("Valid News Article");
        assertThat(valid.domain()).isEqualTo("valid.com"); // Extracted from URL host
    }

    @Test
    @DisplayName("Handles missing or malformed seendate without fabricating Instant.now()")
    void shouldHandleMissingOrMalformedSeendate() {
        String json = """
                {
                  "articles": [
                    {
                      "url": "https://example.com/art1",
                      "title": "Article without seendate"
                    },
                    {
                      "url": "https://example.com/art2",
                      "title": "Article with bad seendate",
                      "seendate": "invalid-timestamp"
                    }
                  ]
                }
                """;

        NewsResponse response = client.parseNewsResponse(json, "global", "ALL", null);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.articles()).hasSize(2);
        assertThat(response.articles().get(0).publishedAt()).isNull();
        assertThat(response.articles().get(1).publishedAt()).isNull();
    }

    @Test
    @DisplayName("Gracefully handles GDELT 5-second rate-limit plain-text response without throwing")
    void shouldHandleRateLimitPlainTextGracefully() {
        String rateLimitText = "Please limit requests to one every 5 seconds or contact kalev.leetaru5@gmail.com for larger queries.";

        NewsResponse response = client.parseNewsResponse(rateLimitText, "global", "ALL", null);

        assertThat(response.status()).isEqualTo("RATE_LIMITED");
        assertThat(response.articles()).isEmpty();
        assertThat(response.totalCount()).isEqualTo(0);
        assertThat(client.getCooldownRemainingMs()).isGreaterThan(0);
    }

    @Test
    @DisplayName("Identifies HTML error pages as UPSTREAM_UNAVAILABLE")
    void shouldHandleHtmlErrorAsUpstreamUnavailable() {
        String htmlError = "<html><body>502 Bad Gateway</body></html>";

        NewsResponse response = client.parseNewsResponse(htmlError, "global", "ALL", null);

        assertThat(response.status()).isEqualTo("UPSTREAM_UNAVAILABLE");
        assertThat(response.articles()).isEmpty();
    }

    @Test
    @DisplayName("Identifies unexpected non-JSON text as INVALID_PAYLOAD")
    void shouldHandleUnexpectedNonJsonAsInvalidPayload() {
        String plainText = "Unexpected raw string response from upstream";

        NewsResponse response = client.parseNewsResponse(plainText, "global", "ALL", null);

        assertThat(response.status()).isEqualTo("INVALID_PAYLOAD");
        assertThat(response.articles()).isEmpty();
    }

    @Test
    @DisplayName("Handles empty response payload cleanly")
    void shouldHandleEmptyPayloadCleanly() {
        NewsResponse response = client.parseNewsResponse("", "global", "ALL", null);

        assertThat(response.status()).isEqualTo("EMPTY");
        assertThat(response.articles()).isEmpty();
    }

    @Test
    @DisplayName("Cooldown throttling prevents outbound call and recovers after expiration")
    void shouldThrottleDuringCooldownAndRecover() {
        client.setCooldownUntilMs(System.currentTimeMillis() + 10000);
        assertThat(client.getCooldownRemainingMs()).isGreaterThan(0);

        NewsResponse throttled = client.fetchNews("global", "ALL", null, "24h", 10);
        assertThat(throttled.status()).isEqualTo("RATE_LIMITED");

        // Reset cooldown to simulate elapsed time
        client.resetCooldown();
        assertThat(client.getCooldownRemainingMs()).isEqualTo(0);
    }

    @Test
    @DisplayName("Handles JSON response with empty articles array as EMPTY")
    void shouldHandleJsonWithEmptyArticlesArrayAsEmpty() {
        String json = "{\"articles\": []}";
        NewsResponse response = client.parseNewsResponse(json, "global", "ALL", null);

        assertThat(response.status()).isEqualTo("EMPTY");
        assertThat(response.articles()).isEmpty();
    }

    @Test
    @DisplayName("Cooldown throttling returns UPSTREAM_UNAVAILABLE when cooldown reason is upstream failure")
    void shouldReturnUpstreamUnavailableDuringUpstreamCooldown() {
        client.setCooldownUntilMs(System.currentTimeMillis() + 10000);
        client.setCooldownReason("UPSTREAM_UNAVAILABLE");

        NewsResponse throttled = client.fetchNews("global", "ALL", null, "24h", 10);
        assertThat(throttled.status()).isEqualTo("UPSTREAM_UNAVAILABLE");

        client.resetCooldown();
    }

    @Test
    @DisplayName("Implements NewsProviderClient interface with correct metadata")
    void shouldImplementNewsProviderClientContract() {
        assertThat(client.getProviderId()).isEqualTo("gdelt");
        client.resetCooldown();
        assertThat(client.isAvailable()).isTrue();

        client.setCooldownUntilMs(System.currentTimeMillis() + 5000);
        assertThat(client.isAvailable()).isFalse();
        client.resetCooldown();
    }

    @Test
    @DisplayName("Validates article URLs correctly")
    void shouldValidateArticleUrls() {
        assertThat(client.isValidArticleUrl("https://example.com/news/1")).isTrue();
        assertThat(client.isValidArticleUrl("http://sub.domain.co.uk/page")).isTrue();
        assertThat(client.isValidArticleUrl("javascript:alert(1)")).isFalse();
        assertThat(client.isValidArticleUrl("ftp://server/file")).isFalse();
        assertThat(client.isValidArticleUrl("not-a-url")).isFalse();
        assertThat(client.isValidArticleUrl(null)).isFalse();
        assertThat(client.isValidArticleUrl("")).isFalse();
    }
}
