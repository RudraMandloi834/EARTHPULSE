package com.earthpulse.api.news;

import com.earthpulse.api.news.dto.LocationNewsResponse;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.NewsService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST Controller for querying global, country, topic, and location news intelligence from GDELT DOC 2.0.
 * Endpoints provide high-resilience querying, bounded caching, and multi-factor ranking.
 */
@RestController
@RequestMapping("/api/v1/news")
@Validated
public class NewsController {

    private final NewsService newsService;
    private final CountryRegistry countryRegistry;

    public NewsController(NewsService newsService) {
        this(newsService, null);
    }

    @Autowired
    public NewsController(NewsService newsService, @Autowired(required = false) CountryRegistry countryRegistry) {
        this.newsService = newsService;
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
    }

    /**
     * Retrieves news intelligence articles across global, country, topic, temporal filters, and optional personalization.
     * Path: GET /api/v1/news?country={country}&region={region}&topic={topic}&q={q}&timespan={timespan}&interests={interests}&personalized={personalized}&sortBy={sortBy}&limit={limit}
     */
    @GetMapping
    public ResponseEntity<NewsResponse> getNews(
            @RequestParam(value = "country", required = false)
            String country,

            @RequestParam(value = "region", defaultValue = "global")
            String region,

            @RequestParam(value = "topic", defaultValue = "ALL")
            String topic,

            @RequestParam(value = "q", required = false)
            String q,

            @RequestParam(value = "timespan", defaultValue = "24h")
            String timespan,

            @RequestParam(value = "interests", required = false)
            String interests,

            @RequestParam(value = "personalized", required = false, defaultValue = "false")
            boolean personalized,

            @RequestParam(value = "sortBy", defaultValue = "ranked")
            String sortBy,

            @RequestParam(value = "limit", defaultValue = "30")
            @Min(value = 1, message = "Limit must be at least 1")
            @Max(value = 100, message = "Limit cannot exceed 100")
            int limit
    ) {
        if (country != null && !country.isBlank() && !countryRegistry.isValidCountry(country)) {
            return ResponseEntity.badRequest().body(
                    NewsResponse.empty(country, region, topic, q, "INVALID_FILTER", sortBy)
            );
        }
        NewsResponse response;
        if (interests == null && !personalized) {
            if (country == null && (sortBy == null || "ranked".equalsIgnoreCase(sortBy))) {
                response = newsService.getNews(region, topic, q, timespan, limit);
            } else {
                response = newsService.getNews(country, region, topic, q, timespan, sortBy, limit);
            }
        } else {
            response = newsService.getNews(
                    country, region, topic, q, timespan, interests, personalized, sortBy, limit
            );
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Lists all supported countries with human-readable names and validated ISO-2 codes.
     * Path: GET /api/v1/news/countries
     */
    @GetMapping("/countries")
    public ResponseEntity<List<CountryRegistry.CountryDefinition>> getSupportedCountries() {
        return ResponseEntity.ok(countryRegistry.getAllCountries());
    }

    /**
     * Retrieves location-aware news intelligence for a specific city with optional personalization.
     * Path: GET /api/v1/news/location?city={city}&region={region}&country={country}&countryCode={countryCode}&timespan={timespan}&interests={interests}&personalized={personalized}&limit={limit}&lat={lat}&lon={lon}
     */
    @GetMapping("/location")
    public ResponseEntity<LocationNewsResponse> getLocationNews(
            @RequestParam("city") @NotBlank(message = "City cannot be blank")
            String city,

            @RequestParam(value = "region", required = false)
            String region,

            @RequestParam(value = "country", required = false)
            String country,

            @RequestParam(value = "countryCode", required = false)
            String countryCode,

            @RequestParam(value = "timespan", defaultValue = "48h")
            String timespan,

            @RequestParam(value = "interests", required = false)
            String interests,

            @RequestParam(value = "personalized", required = false, defaultValue = "false")
            boolean personalized,

            @RequestParam(value = "limit", defaultValue = "30")
            @Min(value = 1, message = "Limit must be at least 1")
            @Max(value = 100, message = "Limit cannot exceed 100")
            int limit,

            @RequestParam(value = "lat", required = false)
            Double lat,

            @RequestParam(value = "lon", required = false)
            Double lon
    ) {
        LocationNewsResponse response;
        if (interests == null && !personalized) {
            response = newsService.getLocationNews(
                    city, region, country, countryCode, timespan, limit, lat, lon
            );
        } else {
            response = newsService.getLocationNews(
                    city, region, country, countryCode, timespan, interests, personalized, limit, lat, lon
            );
        }
        return ResponseEntity.ok(response);
    }
}
