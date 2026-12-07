package com.earthpulse.api.location.client;

import com.earthpulse.api.location.LocationProperties;
import com.earthpulse.api.location.dto.LocationSearchResultDto;
import com.earthpulse.api.location.dto.LocationSearchResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class OpenMeteoGeocodingClientTest {

    private LocationProperties properties;
    private ObjectMapper objectMapper;
    private OpenMeteoGeocodingClient client;

    @BeforeEach
    void setUp() {
        properties = new LocationProperties();
        objectMapper = new ObjectMapper();
        RestClient restClient = mock(RestClient.class);
        client = new OpenMeteoGeocodingClient(properties, restClient, objectMapper);
    }

    @Test
    @DisplayName("Parses authentic Open-Meteo geocoding payload with administrative subdivisions and population")
    void shouldParseGeocodingPayloadSuccessfully() {
        String json = """
                {
                  "results": [
                    {
                      "id": 1275339,
                      "name": "Mumbai",
                      "latitude": 19.07283,
                      "longitude": 72.88261,
                      "elevation": 8.0,
                      "feature_code": "PPLA",
                      "country_code": "IN",
                      "country": "India",
                      "admin1": "Maharashtra",
                      "admin2": "Mumbai Suburban",
                      "population": 12691836,
                      "timezone": "Asia/Kolkata"
                    }
                  ],
                  "generationtime_ms": 0.12
                }
                """;

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(json, "mumbai");

        assertThat(results).hasSize(1);
        LocationSearchResultDto loc = results.get(0);
        assertThat(loc.id()).isEqualTo("geo-1275339");
        assertThat(loc.name()).isEqualTo("Mumbai");
        assertThat(loc.latitude()).isEqualTo(19.07283);
        assertThat(loc.longitude()).isEqualTo(72.88261);
        assertThat(loc.country()).isEqualTo("India");
        assertThat(loc.countryCode()).isEqualTo("IN");
        assertThat(loc.admin1()).isEqualTo("Maharashtra");
        assertThat(loc.admin2()).isEqualTo("Mumbai Suburban");
        assertThat(loc.population()).isEqualTo(12691836L);
        assertThat(loc.type()).isEqualTo("city"); // PPLA is administrative seat
        assertThat(loc.source()).isEqualTo("geocoding");
    }

    @Test
    @DisplayName("Supports international place names with non-ASCII characters and diacritics")
    void shouldHandleInternationalDiacritics() {
        String json = """
                {
                  "results": [
                    {
                      "id": 3448439,
                      "name": "São Paulo",
                      "latitude": -23.5475,
                      "longitude": -46.63611,
                      "feature_code": "PPLA",
                      "country_code": "BR",
                      "country": "Brazil",
                      "admin1": "São Paulo",
                      "population": 12400232
                    }
                  ]
                }
                """;

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(json, "são paulo");

        assertThat(results).hasSize(1);
        assertThat(results.get(0).name()).isEqualTo("São Paulo");
        assertThat(results.get(0).admin1()).isEqualTo("São Paulo");
        assertThat(results.get(0).country()).isEqualTo("Brazil");
    }

    @Test
    @DisplayName("Disambiguates duplicate place names across multiple states and countries")
    void shouldDisambiguateDuplicatePlaceNames() {
        String json = """
                {
                  "results": [
                    {
                      "id": 4409896,
                      "name": "Springfield",
                      "latitude": 37.21533,
                      "longitude": -93.29824,
                      "feature_code": "PPLA2",
                      "country_code": "US",
                      "country": "United States",
                      "admin1": "Missouri",
                      "population": 170188
                    },
                    {
                      "id": 4250542,
                      "name": "Springfield",
                      "latitude": 39.80172,
                      "longitude": -89.64371,
                      "feature_code": "PPLA",
                      "country_code": "US",
                      "country": "United States",
                      "admin1": "Illinois",
                      "population": 114394
                    },
                    {
                      "id": 4951788,
                      "name": "Springfield",
                      "latitude": 42.10148,
                      "longitude": -72.58981,
                      "feature_code": "PPL",
                      "country_code": "US",
                      "country": "United States",
                      "admin1": "Massachusetts",
                      "population": 154341
                    }
                  ]
                }
                """;

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(json, "springfield");

        // Must retain all 3 distinct places because they are in different states!
        assertThat(results).hasSize(3);
        assertThat(results.stream().map(LocationSearchResultDto::admin1))
                .containsExactlyInAnyOrder("Missouri", "Illinois", "Massachusetts");
    }

    @Test
    @DisplayName("Maps small settlements and towns accurately based on population and feature code")
    void shouldMapSmallTownAccurately() {
        String json = """
                {
                  "results": [
                    {
                      "id": 1252636,
                      "name": "Ziro",
                      "latitude": 27.59497,
                      "longitude": 93.83854,
                      "feature_code": "PPL",
                      "country_code": "IN",
                      "country": "India",
                      "admin1": "Arunachal Pradesh",
                      "population": 13893
                    }
                  ]
                }
                """;

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(json, "ziro");

        assertThat(results).hasSize(1);
        LocationSearchResultDto town = results.get(0);
        assertThat(town.name()).isEqualTo("Ziro");
        assertThat(town.admin1()).isEqualTo("Arunachal Pradesh");
        assertThat(town.type()).isEqualTo("town"); // Pop < 100k
    }

    @Test
    @DisplayName("Filters out invalid geographic coordinates outside WGS84 bounds")
    void shouldFilterInvalidCoordinates() {
        String json = """
                {
                  "results": [
                    {
                      "id": 999,
                      "name": "Invalid Location",
                      "latitude": 195.0,
                      "longitude": 45.0,
                      "country": "Nowhere"
                    },
                    {
                      "id": 1000,
                      "name": "Valid Location",
                      "latitude": 45.0,
                      "longitude": -75.0,
                      "country": "Canada",
                      "feature_code": "PPLC"
                    }
                  ]
                }
                """;

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(json, "test");

        assertThat(results).hasSize(1);
        assertThat(results.get(0).name()).isEqualTo("Valid Location");
    }

    @Test
    @DisplayName("Handles missing optional fields gracefully without throwing NPE")
    void shouldHandleMissingOptionalFields() {
        String json = """
                {
                  "results": [
                    {
                      "id": 1234,
                      "name": "Remote Outpost",
                      "latitude": 12.5,
                      "longitude": 45.5
                    }
                  ]
                }
                """;

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(json, "remote");

        assertThat(results).hasSize(1);
        LocationSearchResultDto loc = results.get(0);
        assertThat(loc.name()).isEqualTo("Remote Outpost");
        assertThat(loc.country()).isNull();
        assertThat(loc.admin1()).isNull();
        assertThat(loc.population()).isNull();
        assertThat(loc.type()).isEqualTo("settlement");
    }

    @Test
    @DisplayName("Gracefully handles non-JSON or HTML upstream error payloads")
    void shouldHandleNonJsonPayloadsGracefully() {
        String htmlError = "<html><body>502 Bad Gateway</body></html>";

        List<LocationSearchResultDto> results = client.parseGeocodingResponse(htmlError, "test");
        assertThat(results).isEmpty();
    }

    @Test
    @DisplayName("Handles empty response payload cleanly")
    void shouldHandleEmptyPayloadCleanly() {
        List<LocationSearchResultDto> results = client.parseGeocodingResponse("", "test");
        assertThat(results).isEmpty();
    }
}
