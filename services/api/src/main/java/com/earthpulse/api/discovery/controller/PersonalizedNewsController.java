package com.earthpulse.api.discovery.controller;

import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.discovery.service.PersonalizedDiscoveryService;
import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * REST Controller for Phase 13N Personalized News Discovery & Relevance Engine.
 * Supports stateless GET and privacy-preserving POST contracts with strict no-store cache headers.
 */
@RestController
@RequestMapping("/api/v1/news/personalized")
@Validated
public class PersonalizedNewsController {

    private final PersonalizedDiscoveryService discoveryService;
    private final PersonalizedPreferenceValidator preferenceValidator;

    public PersonalizedNewsController(
            PersonalizedDiscoveryService discoveryService,
            PersonalizedPreferenceValidator preferenceValidator
    ) {
        this.discoveryService = discoveryService;
        this.preferenceValidator = preferenceValidator;
    }

    /**
     * Stateless personalized discovery endpoint via query parameters.
     * Path: GET /api/v1/news/personalized
     */
    @GetMapping
    public ResponseEntity<PersonalizedFeedResponse> getPersonalizedNews(
            @RequestParam(value = "interests", required = false) String interests,
            @RequestParam(value = "categories", required = false) String categories,
            @RequestParam(value = "countries", required = false) String countries,
            @RequestParam(value = "regions", required = false) String regions,
            @RequestParam(value = "cities", required = false) String cities,
            @RequestParam(value = "country", required = false) String country,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "city", required = false) String city,
            @RequestParam(value = "topic", required = false) String topic,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "timeRange", required = false) String timeRange,
            @RequestParam(value = "timespan", required = false) String timespan,
            @RequestParam(value = "minCorroboration", required = false) String minCorroboration,
            @RequestParam(value = "breakingOnly", required = false) Boolean breakingOnly,
            @RequestParam(value = "developingOnly", required = false) Boolean developingOnly,
            @RequestParam(value = "sortBy", defaultValue = "ranked") String sortBy,
            @RequestParam(value = "mode", defaultValue = "top_stories") String mode,
            @RequestParam(value = "personalized", defaultValue = "true") boolean personalized,
            @RequestParam(value = "deduplicate", defaultValue = "true") boolean deduplicate,
            @RequestParam(value = "lat", required = false) Double lat,
            @RequestParam(value = "lon", required = false) Double lon,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        String effectiveTimeRange = (timeRange != null && !timeRange.isBlank()) ? timeRange : timespan;
        PersonalizedDiscoveryRequest request = new PersonalizedDiscoveryRequest(
                preferenceValidator.splitCommaParam(interests),
                preferenceValidator.splitCommaParam(categories),
                preferenceValidator.splitCommaParam(countries),
                preferenceValidator.splitCommaParam(regions),
                preferenceValidator.splitCommaParam(cities),
                country,
                region,
                city,
                topic,
                q,
                effectiveTimeRange,
                minCorroboration,
                breakingOnly,
                developingOnly,
                sortBy,
                mode,
                personalized,
                deduplicate,
                lat,
                lon,
                page,
                size
        );
        return executeDiscovery(request);
    }

    /**
     * Privacy-conscious POST endpoint keeping client preferences out of URL query strings/logs.
     * Path: POST /api/v1/news/personalized
     */
    @PostMapping
    public ResponseEntity<PersonalizedFeedResponse> discoverPersonalizedNews(
            @Valid @RequestBody(required = false) PersonalizedDiscoveryRequest request
    ) {
        return executeDiscovery(request);
    }

    private ResponseEntity<PersonalizedFeedResponse> executeDiscovery(PersonalizedDiscoveryRequest request) {
        PersonalizedFeedResponse response = discoveryService.discoverFeed(request);
        if ("INVALID_FILTER".equalsIgnoreCase(response.status())) {
            return ResponseEntity.badRequest()
                    .cacheControl(CacheControl.noStore())
                    .body(response);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
