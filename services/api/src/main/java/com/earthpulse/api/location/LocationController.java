package com.earthpulse.api.location;

import com.earthpulse.api.location.dto.LocationSearchResponse;
import com.earthpulse.api.location.service.LocationService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing global geographic location search.
 * Path: /api/v1/locations
 */
@RestController
@RequestMapping("/api/v1/locations")
@Validated
public class LocationController {

    private final LocationService locationService;

    public LocationController(LocationService locationService) {
        this.locationService = locationService;
    }

    /**
     * Searches global locations across countries, states, cities, towns, and settlements.
     * Path: GET /api/v1/locations/search?q={query}&count={count}
     */
    @GetMapping("/search")
    public ResponseEntity<LocationSearchResponse> searchLocations(
            @RequestParam("q")
            @NotBlank(message = "Search query must not be blank")
            @Size(min = 2, max = 100, message = "Search query must be between 2 and 100 characters")
            String q,

            @RequestParam(value = "count", defaultValue = "10")
            @Min(value = 1, message = "Count must be at least 1")
            @Max(value = 50, message = "Count must not exceed 50")
            int count
    ) {
        LocationSearchResponse response = locationService.search(q, count);
        return ResponseEntity.ok(response);
    }

    /**
     * Progressive hierarchical geographic labels endpoint for globe rendering.
     * Path: GET /api/v1/locations/labels?level={level}&west={west}&south={south}&east={east}&north={north}&limit={limit}
     */
    @GetMapping("/labels")
    public ResponseEntity<java.util.List<com.earthpulse.api.location.dto.LocationSearchResultDto>> getHierarchicalLabels(
            @RequestParam(value = "level", defaultValue = "A") String level,
            @RequestParam(value = "west", required = false) Double west,
            @RequestParam(value = "south", required = false) Double south,
            @RequestParam(value = "east", required = false) Double east,
            @RequestParam(value = "north", required = false) Double north,
            @RequestParam(value = "limit", defaultValue = "50")
            @Min(value = 1, message = "Limit must be at least 1")
            @Max(value = 100, message = "Limit must not exceed 100")
            int limit
    ) {
        java.util.List<com.earthpulse.api.location.dto.LocationSearchResultDto> labels =
                locationService.getHierarchicalLabels(level, west, south, east, north, limit);
        return ResponseEntity.ok(labels);
    }
}
