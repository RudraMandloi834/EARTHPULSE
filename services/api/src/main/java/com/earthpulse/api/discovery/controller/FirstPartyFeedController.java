package com.earthpulse.api.discovery.controller;

import com.earthpulse.api.discovery.dto.FirstPartyCollectionStatusDto;
import com.earthpulse.api.discovery.dto.FirstPartyFeedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.service.FirstPartyFeedService;
import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * Primary Global News REST Controller backed strictly by EARTHPULSE's
 * first-party collected & processed news database (PostgreSQL + PostGIS).
 */
@RestController
@RequestMapping("/api/v1/news/feed")
@Validated
public class FirstPartyFeedController {

    private final FirstPartyFeedService feedService;
    private final PersonalizedPreferenceValidator preferenceValidator;

    public FirstPartyFeedController(
            FirstPartyFeedService feedService,
            PersonalizedPreferenceValidator preferenceValidator
    ) {
        this.feedService = feedService;
        this.preferenceValidator = preferenceValidator;
    }

    /**
     * Queries the unified first-party Global News feed.
     * Path: GET /api/v1/news/feed
     */
    @GetMapping
    public ResponseEntity<FirstPartyFeedResponse> getFeed(
            @RequestParam(value = "country", required = false) String country,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "city", required = false) String city,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "topic", required = false) String topic,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "timeRange", required = false) String timeRange,
            @RequestParam(value = "timespan", required = false) String timespan,
            @RequestParam(value = "sortBy", defaultValue = "ranked") String sortBy,
            @RequestParam(value = "mode", defaultValue = "top_stories") String mode,
            @RequestParam(value = "minCorroboration", required = false) String minCorroboration,
            @RequestParam(value = "breakingOnly", required = false) Boolean breakingOnly,
            @RequestParam(value = "developingOnly", required = false) Boolean developingOnly,
            @RequestParam(value = "personalized", defaultValue = "false") boolean personalized,
            @RequestParam(value = "interests", required = false) String interests,
            @RequestParam(value = "categories", required = false) String categories,
            @RequestParam(value = "countries", required = false) String countries,
            @RequestParam(value = "regions", required = false) String regions,
            @RequestParam(value = "cities", required = false) String cities,
            @RequestParam(value = "deduplicate", defaultValue = "true") boolean deduplicate,
            @RequestParam(value = "lat", required = false) Double lat,
            @RequestParam(value = "lon", required = false) Double lon,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        String effectiveTimeRange = (timeRange != null && !timeRange.isBlank())
                ? timeRange
                : ((timespan != null && !timespan.isBlank()) ? timespan : "30d");

        String effectiveTopic = (topic != null && !topic.isBlank()) ? topic : category;

        PersonalizedDiscoveryRequest request = new PersonalizedDiscoveryRequest(
                preferenceValidator.splitCommaParam(interests),
                preferenceValidator.splitCommaParam(categories),
                preferenceValidator.splitCommaParam(countries),
                preferenceValidator.splitCommaParam(regions),
                preferenceValidator.splitCommaParam(cities),
                country,
                region,
                city,
                effectiveTopic,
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
        return execute(request);
    }

    /**
     * Privacy-conscious POST endpoint for first-party feed with client preferences.
     * Path: POST /api/v1/news/feed
     */
    @PostMapping
    public ResponseEntity<FirstPartyFeedResponse> postFeed(
            @Valid @RequestBody(required = false) PersonalizedDiscoveryRequest request
    ) {
        PersonalizedDiscoveryRequest normalized = request;
        if (request == null) {
            normalized = new PersonalizedDiscoveryRequest(
                    null, null, null, null, null, null, null, null, null, null,
                    "30d", null, null, null, "ranked", "top_stories", false, true, null, null, 0, 20
            );
        } else if (request.timeRange() == null || request.timeRange().isBlank()) {
            normalized = new PersonalizedDiscoveryRequest(
                    request.interests(), request.categories(), request.countries(), request.regions(), request.cities(),
                    request.country(), request.region(), request.city(), request.topic(), request.q(),
                    "30d", request.minCorroboration(), request.breakingOnly(), request.developingOnly(),
                    request.sortBy(), request.mode(), request.personalized(), request.deduplicate(),
                    request.contextLat(), request.contextLon(), request.page(), request.size()
            );
        }
        return execute(normalized);
    }

    /**
     * Truthful location-scoped first-party news intelligence backed strictly by processed PostgreSQL + PostGIS articles.
     * Ranks strictly LOCAL &gt; REGIONAL &gt; NATIONAL without GDELT dependency or fallback.
     * Path: GET /api/v1/news/feed/location
     */
    @GetMapping("/location")
    public ResponseEntity<FirstPartyFeedResponse> getLocationFeed(
            @RequestParam(value = "city", required = false) String city,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "country", required = false) String country,
            @RequestParam(value = "countryCode", required = false) String countryCode,
            @RequestParam(value = "lat", required = false) Double lat,
            @RequestParam(value = "lon", required = false) Double lon,
            @RequestParam(value = "radiusKm", required = false) Double radiusKm,
            @RequestParam(value = "timeRange", required = false) String timeRange,
            @RequestParam(value = "timespan", required = false) String timespan,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "topic", required = false) String topic,
            @RequestParam(value = "interests", required = false) String interests,
            @RequestParam(value = "personalized", defaultValue = "false") boolean personalized,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", required = false) @Min(1) @Max(100) Integer size,
            @RequestParam(value = "limit", required = false) @Min(1) @Max(100) Integer limit
    ) {
        String effectiveCity = (city != null && !city.isBlank()) ? city : location;
        String effectiveTimeRange = (timeRange != null && !timeRange.isBlank())
                ? timeRange
                : ((timespan != null && !timespan.isBlank()) ? timespan : "48h");
        String effectiveTopic = (topic != null && !topic.isBlank()) ? topic : category;
        int effectiveSize = (size != null) ? size : ((limit != null) ? limit : 30);

        FirstPartyFeedResponse response = feedService.getLocationFeed(
                effectiveCity,
                region,
                country,
                countryCode,
                lat,
                lon,
                radiusKm,
                effectiveTimeRange,
                effectiveTopic,
                preferenceValidator.splitCommaParam(interests),
                personalized,
                page,
                effectiveSize
        );
        if ("INVALID_FILTER".equalsIgnoreCase(response.status())) {
            return ResponseEntity.badRequest()
                    .cacheControl(CacheControl.noStore())
                    .body(response);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * Truthful first-party publisher coverage and collection health status.
     * Path: GET /api/v1/news/feed/status
     */
    @GetMapping("/status")
    public ResponseEntity<FirstPartyCollectionStatusDto> getStatus() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(feedService.getCollectionStatus());
    }

    private ResponseEntity<FirstPartyFeedResponse> execute(PersonalizedDiscoveryRequest request) {
        FirstPartyFeedResponse response = feedService.getFeed(request);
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
