package com.earthpulse.api.geo_category.controller;

import com.earthpulse.api.geo_category.dto.*;
import com.earthpulse.api.geo_category.service.GeographicIntelligenceService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * REST controller for Geographic & Category Intelligence.
 * Exposes endpoints for coverage metrics, category distributions, regional intelligence, and spatial discovery.
 * <p>
 * CORS is handled centrally by {@link com.earthpulse.api.config.WebConfig} for all {@code /api/**}
 * paths. This controller does not override the global CORS configuration with a wildcard origin.
 */
@RestController
@RequestMapping("/api/v1/geographic-intelligence")
@Validated
public class GeographicIntelligenceController {

    private final GeographicIntelligenceService service;

    public GeographicIntelligenceController(GeographicIntelligenceService service) {
        this.service = service;
    }

    /**
     * Retrieves global geographic coverage intelligence.
     * Path: GET /api/v1/geographic-intelligence/coverage
     */
    @GetMapping("/coverage")
    public ResponseEntity<GeographicCoverageDto> getCoverage() {
        return ResponseEntity.ok(service.getGlobalCoverage());
    }

    /**
     * Lists coverage summaries by sovereign country.
     * Path: GET /api/v1/geographic-intelligence/coverage/countries
     */
    @GetMapping("/coverage/countries")
    public ResponseEntity<List<CountryCoverageDto>> getCountryCoverage() {
        return ResponseEntity.ok(service.getCountryCoverage());
    }

    /**
     * Lists coverage summaries by state or province.
     * Path: GET /api/v1/geographic-intelligence/coverage/regions
     */
    @GetMapping("/coverage/regions")
    public ResponseEntity<List<RegionCoverageDto>> getRegionCoverage(
            @RequestParam(value = "countryCode", required = false) String countryCode
    ) {
        return ResponseEntity.ok(service.getRegionCoverage(countryCode));
    }

    /**
     * Lists coverage summaries by city or municipality.
     * Path: GET /api/v1/geographic-intelligence/coverage/cities
     */
    @GetMapping("/coverage/cities")
    public ResponseEntity<List<CityCoverageDto>> getCityCoverage(
            @RequestParam(value = "countryCode", required = false) String countryCode,
            @RequestParam(value = "stateProvince", required = false) String stateProvince
    ) {
        return ResponseEntity.ok(service.getCityCoverage(countryCode, stateProvince));
    }

    /**
     * Lists all 14 canonical news intelligence categories with metadata.
     * Path: GET /api/v1/geographic-intelligence/categories
     */
    @GetMapping("/categories")
    public ResponseEntity<List<CategoryInfoDetailDto>> getCategories() {
        return ResponseEntity.ok(service.getCategories());
    }

    /**
     * Retrieves coverage and geographic distribution for a specific category.
     * Path: GET /api/v1/geographic-intelligence/categories/{categoryId}/coverage
     */
    @GetMapping("/categories/{categoryId}/coverage")
    public ResponseEntity<CategoryCoverageDto> getCategoryCoverage(
            @PathVariable("categoryId") String categoryId
    ) {
        return service.getCategoryCoverage(categoryId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Retrieves deep-dive regional intelligence for a country code, state, or city.
     * Path: GET /api/v1/geographic-intelligence/regions/{regionId}/intelligence
     */
    @GetMapping("/regions/{regionId}/intelligence")
    public ResponseEntity<RegionalIntelligenceDto> getRegionalIntelligence(
            @PathVariable("regionId") String regionId
    ) {
        return service.getRegionalIntelligence(regionId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Discovers verified events occurring within a specified region.
     * Path: GET /api/v1/geographic-intelligence/regions/{regionId}/events
     */
    @GetMapping("/regions/{regionId}/events")
    public ResponseEntity<List<RegionalEventDto>> getRegionalEvents(
            @PathVariable("regionId") String regionId,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(100) int limit
    ) {
        return ResponseEntity.ok(service.getRegionalEvents(regionId, category, limit));
    }

    /**
     * Retrieves historical trends for a region.
     * Path: GET /api/v1/geographic-intelligence/regions/{regionId}/trends
     */
    @GetMapping("/regions/{regionId}/trends")
    public ResponseEntity<GeographicTrendResponseDto> getRegionalTrends(
            @PathVariable("regionId") String regionId,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "timeRange", defaultValue = "7d") String timeRange,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to
    ) {
        return ResponseEntity.ok(service.getTrends(regionId, category, timeRange, from, to, null, null));
    }

    /**
     * Discovers events near coordinates using PostGIS spatial proximity.
     * Path: GET /api/v1/geographic-intelligence/events/nearby
     */
    @GetMapping("/events/nearby")
    public ResponseEntity<List<RegionalEventDto>> getNearbyEvents(
            @RequestParam("lat") double lat,
            @RequestParam("lon") double lon,
            @RequestParam(value = "radiusKm", defaultValue = "50") @Min(1) @Max(1000) double radiusKm,
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(100) int limit
    ) {
        return ResponseEntity.ok(service.getNearbyEvents(lat, lon, radiusKm, limit));
    }

    /**
     * Discovers cross-border events where verified evidence spans multiple nations.
     * Path: GET /api/v1/geographic-intelligence/events/cross-border
     */
    @GetMapping("/events/cross-border")
    public ResponseEntity<List<RegionalEventDto>> getCrossBorderEvents(
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(100) int limit
    ) {
        return ResponseEntity.ok(service.getCrossBorderEvents(limit));
    }

    /**
     * General multi-dimensional trend analysis.
     * Path: GET /api/v1/geographic-intelligence/trends
     */
    @GetMapping("/trends")
    public ResponseEntity<GeographicTrendResponseDto> getTrends(
            @RequestParam(value = "regionId", required = false) String regionId,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "timeRange", defaultValue = "7d") String timeRange,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(value = "corroboration", required = false) String corroboration,
            @RequestParam(value = "isBreaking", required = false) Boolean isBreaking
    ) {
        return ResponseEntity.ok(service.getTrends(regionId, category, timeRange, from, to, corroboration, isBreaking));
    }
}
