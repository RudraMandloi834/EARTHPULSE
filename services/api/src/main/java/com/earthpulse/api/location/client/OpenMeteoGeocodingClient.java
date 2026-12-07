package com.earthpulse.api.location.client;

import com.earthpulse.api.location.LocationProperties;
import com.earthpulse.api.location.dto.LocationSearchResultDto;
import com.earthpulse.api.location.dto.LocationSearchResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Client for Open-Meteo Global Geocoding API.
 * Provides fast, worldwide location resolution across countries, states,
 * cities, towns, and settlements with GeoNames and Natural Earth attribution.
 */
@Component
public class OpenMeteoGeocodingClient {

    private static final Logger log = LoggerFactory.getLogger(OpenMeteoGeocodingClient.class);

    private final LocationProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public OpenMeteoGeocodingClient(LocationProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "EARTHPULSE/1.0 (Earth Intelligence Platform; mailto:admin@earthpulse.local)")
                .defaultHeader("Accept", "application/json")
                .build();
    }

    public OpenMeteoGeocodingClient(LocationProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Searches global locations matching the query.
     */
    public LocationSearchResponse search(String query, int count) {
        if (!properties.isEnabled()) {
            log.info("Geocoding search is disabled via configuration");
            return LocationSearchResponse.empty(query);
        }

        String trimmedQuery = (query == null) ? "" : query.trim();
        if (trimmedQuery.length() < 2) {
            return LocationSearchResponse.empty(trimmedQuery);
        }

        int safeCount = Math.max(1, Math.min(count, properties.getMaxCount()));

        // 1. Direct query against Open-Meteo
        List<LocationSearchResultDto> results = executeGeocodingQuery(trimmedQuery, safeCount);

        // 2. Fallback heuristic: If comma-separated query yielded 0 results (e.g. "Springfield, Illinois"),
        // try querying the primary token ("Springfield") and prioritizing matches in the administrative context.
        if (results.isEmpty() && trimmedQuery.contains(",")) {
            String[] parts = trimmedQuery.split(",");
            String primaryName = parts[0].trim();
            if (primaryName.length() >= 2) {
                List<LocationSearchResultDto> fallbackResults = executeGeocodingQuery(primaryName, safeCount * 2);
                if (!fallbackResults.isEmpty()) {
                    String subContext = parts.length > 1 ? parts[1].trim().toLowerCase() : "";
                    String countryContext = parts.length > 2 ? parts[2].trim().toLowerCase() : "";

                    results = rankWithContext(fallbackResults, primaryName, subContext, countryContext, safeCount);
                }
            }
        }

        return new LocationSearchResponse(
                trimmedQuery,
                results.size(),
                results,
                LocationSearchResponse.DEFAULT_ATTRIBUTION,
                LocationSearchResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false
        );
    }

    private List<LocationSearchResultDto> executeGeocodingQuery(String searchTerm, int count) {
        String uri = UriComponentsBuilder.fromHttpUrl(properties.getGeocodingUrl())
                .queryParam("name", searchTerm)
                .queryParam("count", count)
                .queryParam("language", "en")
                .queryParam("format", "json")
                .build()
                .toUriString();

        try {
            String rawBody = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(String.class);

            return parseGeocodingResponse(rawBody, searchTerm);
        } catch (RestClientResponseException e) {
            log.warn("Open-Meteo geocoding HTTP error {}: {}", e.getStatusCode(), e.getMessage());
            return Collections.emptyList();
        } catch (Exception e) {
            log.warn("Open-Meteo geocoding query failed for '{}': {}", searchTerm, e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Parses and validates raw JSON payload into structured DTOs with deduplication and coordinate checks.
     */
    public List<LocationSearchResultDto> parseGeocodingResponse(String rawBody, String query) {
        if (rawBody == null || rawBody.isBlank()) {
            return Collections.emptyList();
        }

        String trimmed = rawBody.trim();
        if (!trimmed.startsWith("{")) {
            log.warn("Open-Meteo geocoding returned non-JSON response: {}",
                    trimmed.length() > 100 ? trimmed.substring(0, 100) + "..." : trimmed);
            return Collections.emptyList();
        }

        try {
            JsonNode root = objectMapper.readTree(trimmed);
            JsonNode resultsNode = root.path("results");
            if (!resultsNode.isArray() || resultsNode.isEmpty()) {
                return Collections.emptyList();
            }

            List<LocationSearchResultDto> list = new ArrayList<>();
            for (JsonNode item : resultsNode) {
                Double lat = item.hasNonNull("latitude") ? item.path("latitude").asDouble() : null;
                Double lon = item.hasNonNull("longitude") ? item.path("longitude").asDouble() : null;

                // Validate coordinates strictly within WGS84 bounds
                if (!LocationSearchResultDto.isValidCoordinate(lat, lon)) {
                    continue;
                }

                long rawId = item.path("id").asLong(0);
                String id = (rawId > 0) ? "geo-" + rawId : "geo-" + Math.abs(Objects.hash(lat, lon));
                String name = item.path("name").asText("").trim();
                if (name.isEmpty()) {
                    continue;
                }

                String country = item.path("country").asText(null);
                String countryCode = item.path("country_code").asText(null);
                String admin1 = item.path("admin1").asText(null);
                String admin2 = item.path("admin2").asText(null);
                String admin3 = item.path("admin3").asText(null);
                String admin4 = item.path("admin4").asText(null);
                String featureCode = item.path("feature_code").asText(null);
                Long population = item.hasNonNull("population") ? item.path("population").asLong() : null;
                Double elevation = item.hasNonNull("elevation") ? item.path("elevation").asDouble() : null;
                String timezone = item.path("timezone").asText(null);

                String type = determineLocationType(featureCode, population);

                list.add(new LocationSearchResultDto(
                        id,
                        name,
                        lat,
                        lon,
                        country,
                        countryCode,
                        admin1,
                        admin2,
                        admin3,
                        admin4,
                        type,
                        featureCode,
                        population,
                        elevation,
                        timezone,
                        "geocoding"
                ));
            }

            // Deduplicate and rank results
            return deduplicateAndRank(list, query);
        } catch (Exception e) {
            log.error("Failed to parse Open-Meteo geocoding JSON: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Determines locality hierarchy type from GeoNames feature code and population.
     */
    public static String determineLocationType(String featureCode, Long population) {
        if (featureCode == null || featureCode.isBlank()) {
            if (population != null && population >= 100000) return "city";
            if (population != null && population >= 5000) return "town";
            return "settlement";
        }

        String code = featureCode.toUpperCase().trim();

        // Country
        if (code.startsWith("PCL")) {
            return "country";
        }

        // Administrative subdivisions / regions
        if (code.startsWith("ADM") || code.equals("TERR")) {
            return "region";
        }

        // Major cities / Capitals / Administrative seats
        if (code.equals("PPLC") || code.equals("PPLA") || code.equals("PPLA2")
                || code.equals("PPLA3") || code.equals("PPLA4") || code.equals("PPLG")) {
            return "city";
        }

        // Populated place (PPL, PPLX)
        if (code.startsWith("PPL")) {
            if (code.equals("PPLL") || code.equals("PPLW") || code.equals("PPLQ")) {
                return "settlement";
            }
            if (population != null && population >= 100000) {
                return "city";
            }
            return "town";
        }

        if (population != null && population >= 100000) {
            return "city";
        }
        return "town";
    }

    /**
     * Deduplicates equivalent geographic records while carefully preserving distinct places
     * with identical names across different states, provinces, or countries.
     */
    private List<LocationSearchResultDto> deduplicateAndRank(List<LocationSearchResultDto> rawList, String query) {
        List<LocationSearchResultDto> deduplicated = new ArrayList<>();

        for (LocationSearchResultDto candidate : rawList) {
            boolean isDuplicate = deduplicated.stream().anyMatch(existing -> {
                boolean sameName = existing.name().equalsIgnoreCase(candidate.name());
                boolean sameAdmin1 = Objects.equals(
                        existing.admin1() != null ? existing.admin1().toLowerCase() : "",
                        candidate.admin1() != null ? candidate.admin1().toLowerCase() : ""
                );
                boolean sameCountry = Objects.equals(
                        existing.countryCode() != null ? existing.countryCode().toLowerCase() : "",
                        candidate.countryCode() != null ? candidate.countryCode().toLowerCase() : ""
                );
                boolean closeCoord = Math.abs(existing.latitude() - candidate.latitude()) < 0.1
                        && Math.abs(existing.longitude() - candidate.longitude()) < 0.1;

                // Only consider duplicate if in identical administrative region AND close coordinate
                return (sameName && sameAdmin1 && sameCountry) || closeCoord;
            });

            if (!isDuplicate) {
                deduplicated.add(candidate);
            }
        }

        // Rank by exact name match first, then prefix match, then population
        String normalizedQuery = query.toLowerCase().trim();
        deduplicated.sort((a, b) -> {
            boolean aExact = a.name().equalsIgnoreCase(normalizedQuery);
            boolean bExact = b.name().equalsIgnoreCase(normalizedQuery);
            if (aExact != bExact) return aExact ? -1 : 1;

            boolean aPrefix = a.name().toLowerCase().startsWith(normalizedQuery);
            boolean bPrefix = b.name().toLowerCase().startsWith(normalizedQuery);
            if (aPrefix != bPrefix) return aPrefix ? -1 : 1;

            long aPop = a.population() != null ? a.population() : 0;
            long bPop = b.population() != null ? b.population() : 0;
            return Long.compare(bPop, aPop);
        });

        return deduplicated;
    }

    private List<LocationSearchResultDto> rankWithContext(
            List<LocationSearchResultDto> candidates,
            String primaryName,
            String subContext,
            String countryContext,
            int maxCount
    ) {
        List<LocationSearchResultDto> sorted = new ArrayList<>(candidates);
        sorted.sort((a, b) -> {
            int aScore = scoreContextMatch(a, primaryName, subContext, countryContext);
            int bScore = scoreContextMatch(b, primaryName, subContext, countryContext);
            if (aScore != bScore) return Integer.compare(bScore, aScore); // Higher score first

            long aPop = a.population() != null ? a.population() : 0;
            long bPop = b.population() != null ? b.population() : 0;
            return Long.compare(bPop, aPop);
        });

        return sorted.stream().limit(maxCount).toList();
    }

    private int scoreContextMatch(LocationSearchResultDto loc, String primary, String sub, String country) {
        int score = 0;
        if (loc.name().equalsIgnoreCase(primary)) score += 10;
        if (!sub.isEmpty()) {
            if (loc.admin1() != null && loc.admin1().toLowerCase().contains(sub)) score += 8;
            if (loc.country() != null && loc.country().toLowerCase().contains(sub)) score += 6;
        }
        if (!country.isEmpty()) {
            if (loc.country() != null && loc.country().toLowerCase().contains(country)) score += 10;
            if (loc.countryCode() != null && loc.countryCode().equalsIgnoreCase(country)) score += 10;
        }
        return score;
    }
}
