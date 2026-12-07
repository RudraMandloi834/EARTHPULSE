package com.earthpulse.api.geo_category.service;

import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.geo_category.dto.*;
import com.earthpulse.api.geo_category.repository.GeographicIntelligenceRepository;
import com.earthpulse.api.intelligence.entity.EventCorroborationSnapshotEntity;
import com.earthpulse.api.intelligence.repository.EventCorroborationSnapshotRepository;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Deterministic Geographic Intelligence Engine.
 *
 * Computes coverage, spatial regional intelligence, and cross-border event discovery
 * using verified PostGIS spatial relationships and immutable publisher metadata.
 *
 * Strict Invariants:
 * 1. Article volume != Real-world incident volume or human risk.
 * 2. Uncorroborated or vague geographic mentions are strictly preserved as UNCERTAIN.
 * 3. Never fabricates coordinates, administrative boundaries, or incident impact polygons.
 */
@Component
public class GeographicIntelligenceEngine {

    private static final Logger log = LoggerFactory.getLogger(GeographicIntelligenceEngine.class);

    private static final String NOTICE_VOLUME_DISCLAIMER =
            "News coverage volume reflects reporting density and publisher presence, not real-world incident frequency or human risk.";

    private static final List<String> CORROBORATED_TIERS = List.of(
            "DEVELOPING", "MODERATE", "STRONG", "HIGHLY_CORROBORATED"
    );

    private final GeographicIntelligenceRepository geoRepository;
    private final CollectedArticleRepository collectedRepository;
    private final EventCorroborationSnapshotRepository snapshotRepository;
    private final EventRepository eventRepository;
    private final GeographicKnowledgeRegistry knowledgeRegistry;
    private final CountryRegistry countryRegistry;

    public GeographicIntelligenceEngine(
            GeographicIntelligenceRepository geoRepository,
            CollectedArticleRepository collectedRepository,
            EventCorroborationSnapshotRepository snapshotRepository,
            EventRepository eventRepository,
            GeographicKnowledgeRegistry knowledgeRegistry,
            CountryRegistry countryRegistry
    ) {
        this.geoRepository = geoRepository;
        this.collectedRepository = collectedRepository;
        this.snapshotRepository = snapshotRepository;
        this.eventRepository = eventRepository;
        this.knowledgeRegistry = knowledgeRegistry;
        this.countryRegistry = countryRegistry;
    }

    /**
     * Computes global-level coverage intelligence.
     */
    public GeographicCoverageDto computeGlobalCoverage() {
        long totalCollected = (collectedRepository != null) ? collectedRepository.count() : 0L;
        long totalProcessed = geoRepository.countTotalProcessed();
        long distinctPublishers = geoRepository.countDistinctPublishers();
        long localizedArticles = geoRepository.countLocalizedArticles();
        Instant latestPublishedAt = geoRepository.findLatestPublishedAt().orElse(null);

        long corroboratedEvents = 0L;
        long breakingEvents = 0L;
        if (snapshotRepository != null) {
            corroboratedEvents = snapshotRepository.countByCorroborationStrengthIn(CORROBORATED_TIERS);
            breakingEvents = snapshotRepository.countByIsBreakingTrue();
        }

        Map<String, Long> categoryDist = new LinkedHashMap<>();
        for (Object[] row : geoRepository.countCategoryDistribution()) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                categoryDist.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }

        double coveragePercent = (totalProcessed > 0)
                ? (double) localizedArticles / (double) totalProcessed
                : 0.0;
        coveragePercent = Math.round(coveragePercent * 1000.0) / 1000.0;

        String freshness = calculateFreshness(latestPublishedAt);

        return new GeographicCoverageDto(
                "GLOBAL",
                "GLOBAL",
                "Global Coverage",
                totalCollected,
                totalProcessed,
                distinctPublishers,
                corroboratedEvents,
                breakingEvents,
                categoryDist,
                latestPublishedAt,
                coveragePercent,
                freshness,
                NOTICE_VOLUME_DISCLAIMER
        );
    }

    /**
     * Lists coverage summaries across all sovereign countries observed in the archive.
     */
    public List<CountryCoverageDto> getCountryCoverageList() {
        List<Object[]> rows = geoRepository.getCountryCoverageAggregates();
        List<CountryCoverageDto> result = new ArrayList<>();

        for (Object[] r : rows) {
            String code = (r[0] != null) ? r[0].toString() : "UNKNOWN";
            String rawName = (r[1] != null) ? r[1].toString() : code;
            long articles = (r[2] != null) ? ((Number) r[2]).longValue() : 0L;
            long publishers = (r[3] != null) ? ((Number) r[3]).longValue() : 0L;
            Instant latest = parseInstant(r[4]);
            Double avgLat = (r[5] != null) ? ((Number) r[5]).doubleValue() : null;
            Double avgLon = (r[6] != null) ? ((Number) r[6]).doubleValue() : null;

            // Enhance with Knowledge Registry centroids if average is null
            String displayName = rawName;
            Double finalLat = avgLat;
            Double finalLon = avgLon;

            Optional<GeographicKnowledgeRegistry.GeoPlace> placeOpt = knowledgeRegistry.lookupCountryByCode(code);
            if (placeOpt.isPresent()) {
                displayName = placeOpt.get().name();
                if (finalLat == null) finalLat = placeOpt.get().latitude();
                if (finalLon == null) finalLon = placeOpt.get().longitude();
            } else if (countryRegistry != null && countryRegistry.resolve(code).isPresent()) {
                displayName = countryRegistry.resolve(code).get().name();
            }

            // Top categories for country
            Map<String, Long> topCategories = new LinkedHashMap<>();
            List<Object[]> catRows = geoRepository.getRegionalCategoryDistribution(code, null, null);
            for (Object[] cr : catRows) {
                if (cr != null && cr.length >= 2 && cr[0] != null && cr[1] != null) {
                    topCategories.put(cr[0].toString(), ((Number) cr[1]).longValue());
                    if (topCategories.size() >= 3) break;
                }
            }

            result.add(new CountryCoverageDto(
                    code,
                    displayName,
                    finalLat,
                    finalLon,
                    articles,
                    publishers,
                    0L,
                    0L,
                    topCategories,
                    latest,
                    calculateFreshness(latest)
            ));
        }

        return result;
    }

    /**
     * Lists region/state coverage summaries, optionally filtered by country.
     */
    public List<RegionCoverageDto> getRegionCoverageList(String countryCode) {
        String cleanCode = (countryCode != null && !countryCode.isBlank() && !"ALL".equalsIgnoreCase(countryCode))
                ? countryCode.trim().toUpperCase(Locale.ROOT)
                : null;

        List<Object[]> rows = geoRepository.getRegionCoverageAggregates(cleanCode);
        List<RegionCoverageDto> result = new ArrayList<>();

        for (Object[] r : rows) {
            String regionName = (r[0] != null) ? r[0].toString() : "Unknown";
            String code = (r[1] != null) ? r[1].toString() : "";
            String countryName = (r[2] != null) ? r[2].toString() : code;
            long articles = (r[3] != null) ? ((Number) r[3]).longValue() : 0L;
            long publishers = (r[4] != null) ? ((Number) r[4]).longValue() : 0L;
            Instant latest = parseInstant(r[5]);

            Map<String, Long> topCategories = new LinkedHashMap<>();
            List<Object[]> catRows = geoRepository.getRegionalCategoryDistribution(code, regionName, null);
            for (Object[] cr : catRows) {
                if (cr != null && cr.length >= 2 && cr[0] != null && cr[1] != null) {
                    topCategories.put(cr[0].toString(), ((Number) cr[1]).longValue());
                    if (topCategories.size() >= 3) break;
                }
            }

            result.add(new RegionCoverageDto(
                    regionName,
                    code,
                    countryName,
                    articles,
                    publishers,
                    0L,
                    topCategories,
                    latest
            ));
        }

        return result;
    }

    /**
     * Lists city coverage summaries, optionally filtered by country and state.
     */
    public List<CityCoverageDto> getCityCoverageList(String countryCode, String stateProvince) {
        String cleanCode = (countryCode != null && !countryCode.isBlank() && !"ALL".equalsIgnoreCase(countryCode))
                ? countryCode.trim().toUpperCase(Locale.ROOT)
                : null;
        String cleanState = (stateProvince != null && !stateProvince.isBlank() && !"ALL".equalsIgnoreCase(stateProvince))
                ? stateProvince.trim()
                : null;

        List<Object[]> rows = geoRepository.getCityCoverageAggregates(cleanCode, cleanState);
        List<CityCoverageDto> result = new ArrayList<>();

        for (Object[] r : rows) {
            String cityName = (r[0] != null) ? r[0].toString() : "Unknown";
            String state = (r[1] != null) ? r[1].toString() : null;
            String code = (r[2] != null) ? r[2].toString() : null;
            long articles = (r[3] != null) ? ((Number) r[3]).longValue() : 0L;
            long publishers = (r[4] != null) ? ((Number) r[4]).longValue() : 0L;
            Instant latest = parseInstant(r[5]);
            Double lat = (r[6] != null) ? ((Number) r[6]).doubleValue() : null;
            Double lon = (r[7] != null) ? ((Number) r[7]).doubleValue() : null;

            // Fill coordinates from registry if needed
            if (lat == null || lon == null) {
                Optional<GeographicKnowledgeRegistry.GeoPlace> cityPlace = knowledgeRegistry.lookup(cityName);
                if (cityPlace.isPresent() && "CITY".equals(cityPlace.get().type())) {
                    lat = cityPlace.get().latitude();
                    lon = cityPlace.get().longitude();
                }
            }

            result.add(new CityCoverageDto(
                    cityName,
                    state,
                    code,
                    lat,
                    lon,
                    articles,
                    publishers,
                    0L,
                    latest
            ));
        }

        return result;
    }

    /**
     * Retrieves a deep-dive intelligence dossier for a specific region identifier.
     */
    public Optional<RegionalIntelligenceDto> getRegionalIntelligence(String regionId) {
        if (regionId == null || regionId.isBlank()) return Optional.empty();
        String cleanId = regionId.trim();

        // 1. Check if Country (2-letter ISO code or full country name)
        if (cleanId.length() == 2) {
            String code = cleanId.toUpperCase(Locale.ROOT);
            Optional<GeographicKnowledgeRegistry.GeoPlace> countryPlace = knowledgeRegistry.lookupCountryByCode(code);
            String countryName = countryPlace.map(GeographicKnowledgeRegistry.GeoPlace::name).orElse(code);
            Double lat = countryPlace.map(GeographicKnowledgeRegistry.GeoPlace::latitude).orElse(null);
            Double lon = countryPlace.map(GeographicKnowledgeRegistry.GeoPlace::longitude).orElse(null);

            return Optional.of(buildRegionalIntelligence(
                    code, "COUNTRY", countryName, code, null, null, lat, lon
            ));
        }

        // 2. Check Knowledge Registry for State or City
        Optional<GeographicKnowledgeRegistry.GeoPlace> placeOpt = knowledgeRegistry.lookup(cleanId);
        if (placeOpt.isPresent()) {
            GeographicKnowledgeRegistry.GeoPlace place = placeOpt.get();
            String type = place.type();
            String name = place.name();
            String code = place.countryCode();
            Double lat = place.latitude();
            Double lon = place.longitude();

            if ("STATE".equalsIgnoreCase(type)) {
                return Optional.of(buildRegionalIntelligence(
                        name, "STATE", name, code, name, null, lat, lon
                ));
            } else if ("CITY".equalsIgnoreCase(type)) {
                return Optional.of(buildRegionalIntelligence(
                        name, "CITY", name, code, place.stateProvince(), name, lat, lon
                ));
            } else if ("COUNTRY".equalsIgnoreCase(type)) {
                return Optional.of(buildRegionalIntelligence(
                        code != null ? code : name, "COUNTRY", name, code, null, null, lat, lon
                ));
            }
        }

        // 3. Fallback: Query database directly for matching state or city
        List<Object[]> stateRows = geoRepository.getRegionCoverageAggregates(null);
        for (Object[] r : stateRows) {
            if (r[0] != null && cleanId.equalsIgnoreCase(r[0].toString())) {
                String state = r[0].toString();
                String code = (r[1] != null) ? r[1].toString() : null;
                return Optional.of(buildRegionalIntelligence(
                        state, "STATE", state, code, state, null, null, null
                ));
            }
        }

        List<Object[]> cityRows = geoRepository.getCityCoverageAggregates(null, null);
        for (Object[] r : cityRows) {
            if (r[0] != null && cleanId.equalsIgnoreCase(r[0].toString())) {
                String city = r[0].toString();
                String state = (r[1] != null) ? r[1].toString() : null;
                String code = (r[2] != null) ? r[2].toString() : null;
                Double lat = (r[6] != null) ? ((Number) r[6]).doubleValue() : null;
                Double lon = (r[7] != null) ? ((Number) r[7]).doubleValue() : null;
                return Optional.of(buildRegionalIntelligence(
                        city, "CITY", city, code, state, city, lat, lon
                ));
            }
        }

        // 4. Preserve uncertain classification
        return Optional.of(new RegionalIntelligenceDto(
                cleanId,
                "UNCERTAIN",
                cleanId,
                null,
                null,
                null,
                0L,
                0L,
                0L,
                0L,
                Collections.emptyMap(),
                Collections.emptyMap(),
                Collections.emptyList(),
                Collections.emptyList(),
                null,
                "UNOBSERVED",
                "No verified geographic coordinates or archive observations found for identifier."
        ));
    }

    private RegionalIntelligenceDto buildRegionalIntelligence(
            String regionId,
            String regionType,
            String displayName,
            String countryCode,
            String stateProvince,
            String city,
            Double latitude,
            Double longitude
    ) {
        Map<String, Long> catDist = new LinkedHashMap<>();
        List<Object[]> catRows = geoRepository.getRegionalCategoryDistribution(countryCode, stateProvince, city);
        long totalArticles = 0L;
        for (Object[] cr : catRows) {
            if (cr != null && cr.length >= 2 && cr[0] != null && cr[1] != null) {
                long c = ((Number) cr[1]).longValue();
                catDist.put(cr[0].toString(), c);
                totalArticles += c;
            }
        }

        List<String> topPublishers = geoRepository.getTopPublishersForRegion(countryCode, stateProvince, city, 8);

        // Fetch recent events in region
        List<RegionalEventDto> events = discoverRegionalEvents(countryCode, stateProvince, city, 10);

        long corroboratedEvents = events.stream()
                .filter(e -> CORROBORATED_TIERS.contains(e.corroborationStrength()))
                .count();
        long breakingEvents = events.stream()
                .filter(RegionalEventDto::isBreaking)
                .count();

        Map<String, Long> corroborationBreakdown = new LinkedHashMap<>();
        for (RegionalEventDto ev : events) {
            String strength = ev.corroborationStrength() != null ? ev.corroborationStrength() : "UNCONFIRMED";
            corroborationBreakdown.put(strength, corroborationBreakdown.getOrDefault(strength, 0L) + 1);
        }

        Instant latestObservedAt = null;
        if (!events.isEmpty()) {
            latestObservedAt = events.get(0).eventTime();
        }

        return new RegionalIntelligenceDto(
                regionId,
                regionType,
                displayName,
                countryCode,
                latitude,
                longitude,
                totalArticles,
                topPublishers.size(),
                corroboratedEvents,
                breakingEvents,
                catDist,
                corroborationBreakdown,
                events,
                topPublishers,
                latestObservedAt,
                calculateFreshness(latestObservedAt),
                NOTICE_VOLUME_DISCLAIMER
        );
    }

    /**
     * Discovers verified events occurring within a specified region.
     */
    public List<RegionalEventDto> discoverRegionalEvents(
            String countryCode,
            String stateProvince,
            String city,
            int limit
    ) {
        // Query recent events from eventRepository
        List<EventEntity> rawEvents = eventRepository.findAll(
                org.springframework.data.domain.PageRequest.of(
                        0,
                        Math.max(1, Math.min(100, limit * 3)),
                        org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "eventTime")
                )
        ).getContent();

        List<RegionalEventDto> matched = new ArrayList<>();
        for (EventEntity ev : rawEvents) {
            // Determine geographic proximity or match
            boolean matches = true;
            if (countryCode != null && !"ALL".equalsIgnoreCase(countryCode)) {
                // If title or summary contains country or country demonym
                String text = (ev.getTitle() + " " + ev.getSummary()).toLowerCase(Locale.ROOT);
                boolean containsCountry = text.contains(countryCode.toLowerCase(Locale.ROOT));
                Optional<CountryRegistry.CountryDefinition> def = (countryRegistry != null)
                        ? countryRegistry.resolve(countryCode)
                        : Optional.empty();
                if (def.isPresent()) {
                    for (String tok : def.get().subjectTokens()) {
                        if (text.contains(tok.toLowerCase(Locale.ROOT))) {
                            containsCountry = true;
                            break;
                        }
                    }
                }
                if (!containsCountry) {
                    matches = false;
                }
            }

            if (stateProvince != null && !stateProvince.isBlank()) {
                String text = (ev.getTitle() + " " + ev.getSummary()).toLowerCase(Locale.ROOT);
                if (!text.contains(stateProvince.toLowerCase(Locale.ROOT))) {
                    matches = false;
                }
            }

            if (city != null && !city.isBlank()) {
                String text = (ev.getTitle() + " " + ev.getSummary()).toLowerCase(Locale.ROOT);
                if (!text.contains(city.toLowerCase(Locale.ROOT))) {
                    matches = false;
                }
            }

            if (matches) {
                // Check snapshot for corroboration & breaking status
                String strength = "SINGLE_SOURCE";
                boolean isBreaking = false;
                boolean isCrossBorder = false;
                List<String> affectedCountries = new ArrayList<>();

                if (snapshotRepository != null) {
                    Optional<EventCorroborationSnapshotEntity> snap = snapshotRepository.findByClusterId("cluster-" + ev.getId());
                    if (snap.isPresent()) {
                        strength = snap.get().getCorroborationStrength();
                        isBreaking = snap.get().isBreaking();
                        if (snap.get().getDistinctCountriesCount() > 1) {
                            isCrossBorder = true;
                        }
                    }
                }

                if (countryCode != null) {
                    affectedCountries.add(countryCode);
                }

                matched.add(new RegionalEventDto(
                        ev.getId(),
                        ev.getTitle(),
                        ev.getCategory() != null ? ev.getCategory().name() : "NEWS",
                        ev.getSeverity() != null ? ev.getSeverity().name() : "MEDIUM",
                        ev.getLatitude(),
                        ev.getLongitude(),
                        countryCode,
                        stateProvince,
                        city,
                        isCrossBorder,
                        affectedCountries,
                        strength,
                        isBreaking,
                        ev.getEventTime()
                ));

                if (matched.size() >= limit) break;
            }
        }

        return matched;
    }

    /**
     * Discovers events near coordinates using verified PostGIS spatial relationships.
     */
    public List<RegionalEventDto> discoverNearbyEvents(double lat, double lon, double radiusKm, int limit) {
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return Collections.emptyList();
        }

        double radiusMeters = Math.max(1000.0, Math.min(2_000_000.0, radiusKm * 1000.0));
        int boundLimit = Math.max(1, Math.min(50, limit));

        // Spatial query against articles within radius
        List<ProcessedArticleEntity> nearbyArticles = geoRepository.findArticlesInRadius(lat, lon, radiusMeters, boundLimit);

        List<RegionalEventDto> results = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        for (ProcessedArticleEntity pa : nearbyArticles) {
            String artId = (pa.getId() != null) ? pa.getId().toString() : (pa.getCanonicalUrl() != null ? pa.getCanonicalUrl() : UUID.randomUUID().toString());
            if (seenIds.add(artId)) {
                results.add(new RegionalEventDto(
                        "art-" + artId,
                        pa.getTitle(),
                        pa.getPrimaryCategory(),
                        "MEDIUM",
                        pa.getLatitude(),
                        pa.getLongitude(),
                        pa.getCountryCode(),
                        pa.getStateProvince(),
                        pa.getCity(),
                        false,
                        pa.getCountryCode() != null ? List.of(pa.getCountryCode()) : Collections.emptyList(),
                        pa.isSyndicated() ? "DEVELOPING" : "SINGLE_SOURCE",
                        false,
                        pa.getNormalizedPublishedAt() != null ? pa.getNormalizedPublishedAt() : pa.getCreatedAt()
                ));
            }
        }

        return results;
    }

    /**
     * Discovers cross-border incidents where verified evidence spans sovereign borders.
     */
    public List<RegionalEventDto> discoverCrossBorderEvents(int limit) {
        if (snapshotRepository == null) return Collections.emptyList();

        List<EventCorroborationSnapshotEntity> crossBorderSnaps =
                snapshotRepository.findByDistinctCountriesCountGreaterThan(1);

        List<RegionalEventDto> results = new ArrayList<>();
        for (EventCorroborationSnapshotEntity snap : crossBorderSnaps) {
            results.add(new RegionalEventDto(
                    snap.getClusterId(),
                    "Multi-National Corroborated Incident: " + snap.getClusterId(),
                    "CROSS_BORDER",
                    "HIGH",
                    null,
                    null,
                    null,
                    null,
                    null,
                    true,
                    Collections.emptyList(),
                    snap.getCorroborationStrength(),
                    snap.isBreaking(),
                    snap.getCalculatedAt()
            ));
            if (results.size() >= limit) break;
        }

        return results;
    }

    private String calculateFreshness(Instant timestamp) {
        if (timestamp == null) return "UNOBSERVED";
        Duration age = Duration.between(timestamp, Instant.now());
        if (age.isNegative()) return "FRESH";
        if (age.toHours() < 24) return "FRESH";
        if (age.toHours() < 72) return "RECENT";
        return "DORMANT";
    }

    private Instant parseInstant(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Instant inst) return inst;
        if (obj instanceof java.sql.Timestamp ts) return ts.toInstant();
        if (obj instanceof java.util.Date d) return d.toInstant();
        if (obj instanceof String s) {
            try {
                return Instant.parse(s);
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
