package com.earthpulse.api.publisher;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.publisher.dto.*;
import com.earthpulse.api.publisher.service.PublisherRegistryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST controller exposing endpoints for the Global Publisher Discovery and Source Registry.
 * Provides publisher query, multi-attribute filtering, feed discovery, health status, and administrative controls.
 */
@RestController
@RequestMapping("/api/v1/publishers")
@Validated
public class PublisherController {

    private final PublisherRegistryService registryService;

    public PublisherController(PublisherRegistryService registryService) {
        this.registryService = registryService;
    }

    /**
     * Lists publishers with multi-attribute filtering, text search, and pagination.
     */
    @GetMapping
    public ResponseEntity<PagedResponse<PublisherDto>> getPublishers(
            @RequestParam(value = "country", required = false) String country,
            @RequestParam(value = "countryCode", required = false) String countryCode,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "publisherType", required = false) String publisherType,
            @RequestParam(value = "eligibility", required = false) String eligibility,
            @RequestParam(value = "health", required = false) String health,
            @RequestParam(value = "active", required = false) Boolean active,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(value = "sortBy", defaultValue = "createdAt") String sortBy,
            @RequestParam(value = "sortDir", defaultValue = "desc") String sortDir
    ) {
        PagedResponse<PublisherDto> response = registryService.getPublishers(
                country, countryCode, region, publisherType, eligibility, health, active, category, q,
                page, size, sortBy, sortDir
        );
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves aggregated registry summary metrics.
     */
    @GetMapping("/summary")
    public ResponseEntity<PublisherSummaryDto> getSummary() {
        PublisherSummaryDto summary = registryService.getSummary();
        return ResponseEntity.ok(summary);
    }

    /**
     * Retrieves details for a specific publisher by ID.
     */
    @GetMapping("/{id}")
    public ResponseEntity<PublisherDto> getPublisherById(@PathVariable("id") UUID id) {
        PublisherDto dto = registryService.getPublisherById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Publisher not found with id: " + id));
        return ResponseEntity.ok(dto);
    }

    /**
     * Retrieves all sources belonging to a publisher.
     */
    @GetMapping("/{id}/sources")
    public ResponseEntity<List<PublisherSourceDto>> getPublisherSources(@PathVariable("id") UUID id) {
        List<PublisherSourceDto> sources = registryService.getSourcesByPublisherId(id);
        return ResponseEntity.ok(sources);
    }

    /**
     * Retrieves health status and recent check results for a publisher.
     */
    @GetMapping("/{id}/health")
    public ResponseEntity<PublisherHealthDto> getPublisherHealth(@PathVariable("id") UUID id) {
        PublisherHealthDto health = registryService.getPublisherHealth(id);
        return ResponseEntity.ok(health);
    }

    /**
     * Runs controlled publisher discovery on a domain or URL.
     */
    @PostMapping("/discover")
    public ResponseEntity<DiscoverPublisherRequest.DiscoveryResult> discoverPublisher(
            @Valid @RequestBody DiscoverPublisherRequest request
    ) {
        DiscoverPublisherRequest.DiscoveryResult result = registryService.discoverPublisher(request);
        return ResponseEntity.status(HttpStatus.OK).body(result);
    }

    /**
     * Re-evaluates robots.txt policy and health for a publisher and its sources.
     */
    @PostMapping("/{id}/recheck")
    public ResponseEntity<PublisherDto> recheckPublisher(@PathVariable("id") UUID id) {
        PublisherDto dto = registryService.recheckPublisher(id);
        return ResponseEntity.ok(dto);
    }

    /**
     * Administratively disables a publisher and all associated sources.
     */
    @PostMapping("/{id}/disable")
    public ResponseEntity<PublisherDto> disablePublisher(@PathVariable("id") UUID id) {
        PublisherDto dto = registryService.disablePublisher(id);
        return ResponseEntity.ok(dto);
    }
}
