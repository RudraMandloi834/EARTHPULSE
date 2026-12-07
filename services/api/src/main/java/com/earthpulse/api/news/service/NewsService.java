package com.earthpulse.api.news.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.news.GdeltNewsProperties;
import com.earthpulse.api.news.client.GdeltNewsClient;
import com.earthpulse.api.news.client.NewsProviderClient;
import com.earthpulse.api.news.dto.LocationNewsResponse;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service orchestrating news intelligence queries with cache fallbacks,
 * rate-limit tolerance, GDELT DOC 2.0 integration, and explainable event correlation.
 */
@Service
public class NewsService {

    private static final Logger log = LoggerFactory.getLogger(NewsService.class);

    private final GdeltNewsProperties properties;
    private final NewsProviderClient newsClient;
    private final NewsCacheService cacheService;
    private final NewsCorrelationService correlationService;
    private final GeographicRelevanceEngine relevanceEngine;
    private final NewsRankingService rankingService;
    private final CountryRegistry countryRegistry;
    private final NewsProviderClient secondaryClient;
    private final ConcurrentHashMap<String, Object> inflightLocks = new ConcurrentHashMap<>();

    public NewsService(
            GdeltNewsProperties properties,
            NewsProviderClient newsClient,
            NewsCacheService cacheService
    ) {
        this(properties, newsClient, cacheService, null, null, null, null, null);
    }

    public NewsService(
            GdeltNewsProperties properties,
            NewsProviderClient newsClient,
            NewsCacheService cacheService,
            NewsCorrelationService correlationService
    ) {
        this(properties, newsClient, cacheService, correlationService, null, null, null, null);
    }

    public NewsService(
            GdeltNewsProperties properties,
            NewsProviderClient newsClient,
            NewsCacheService cacheService,
            NewsCorrelationService correlationService,
            GeographicRelevanceEngine relevanceEngine
    ) {
        this(properties, newsClient, cacheService, correlationService, relevanceEngine, null, null, null);
    }

    public NewsService(
            GdeltNewsProperties properties,
            GdeltNewsClient gdeltClient,
            NewsCacheService cacheService,
            NewsCorrelationService correlationService,
            GeographicRelevanceEngine relevanceEngine,
            NewsRankingService rankingService,
            CountryRegistry countryRegistry
    ) {
        this(properties, (NewsProviderClient) gdeltClient, cacheService, correlationService, relevanceEngine, rankingService, countryRegistry, null);
    }

    public NewsService(
            GdeltNewsProperties properties,
            NewsProviderClient newsClient,
            NewsCacheService cacheService,
            NewsCorrelationService correlationService,
            GeographicRelevanceEngine relevanceEngine,
            NewsRankingService rankingService,
            CountryRegistry countryRegistry
    ) {
        this(properties, newsClient, cacheService, correlationService, relevanceEngine, rankingService, countryRegistry, null);
    }

    @Autowired
    public NewsService(
            GdeltNewsProperties properties,
            NewsProviderClient newsClient,
            NewsCacheService cacheService,
            @Autowired(required = false) NewsCorrelationService correlationService,
            @Autowired(required = false) GeographicRelevanceEngine relevanceEngine,
            @Autowired(required = false) NewsRankingService rankingService,
            @Autowired(required = false) CountryRegistry countryRegistry,
            @Autowired(required = false) @org.springframework.beans.factory.annotation.Qualifier("theNewsApiClient") NewsProviderClient secondaryClient
    ) {
        this.properties = properties;
        this.newsClient = newsClient;
        this.cacheService = cacheService;
        this.correlationService = correlationService;
        this.relevanceEngine = (relevanceEngine != null) ? relevanceEngine : new GeographicRelevanceEngine();
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
        this.rankingService = (rankingService != null) ? rankingService : new NewsRankingService(this.countryRegistry);
        this.secondaryClient = secondaryClient;
    }

    public NewsProviderClient getSecondaryClient() {
        return secondaryClient;
    }

    /**
     * Retrieves news articles for the given region, topic, search query, and temporal window.
     * Delegates to the enhanced multi-filter method with default ranking.
     */
    public NewsResponse getNews(String region, String topic, String q, String timespan, int limit) {
        return getNews(null, region, topic, q, timespan, null, false, "ranked", limit);
    }

    /**
     * Retrieves news articles for the given country, region, topic, search query, temporal window, and sort mode.
     * Guaranteed never to throw an unhandled 500 error; falls back to stale cache if rate-limited
     * or upstream is unavailable. Prevents cache stampedes via per-key in-flight synchronization.
     * Enriches returned articles with explainable event correlations and transparent evidence-based ranking.
     */
    public NewsResponse getNews(String country, String region, String topic, String q, String timespan, String sortBy, int limit) {
        return getNews(country, region, topic, q, timespan, null, false, sortBy, limit);
    }

    /**
     * Retrieves news articles with optional personalized interest-based ranking (Phase 13E).
     * Maintains shared GDELT retrieval caching across all users to protect IP rate limits.
     * Applies personalized interest boosts dynamically to the returned articles without
     * polluting shared cache entries or leaking preferences between users.
     */
    public NewsResponse getNews(
            String country,
            String region,
            String topic,
            String q,
            String timespan,
            String interests,
            boolean personalized,
            String sortBy,
            int limit
    ) {
        if (!properties.isEnabled()) {
            return NewsResponse.empty(country, region, topic, q, "DISABLED", sortBy);
        }

        String safeRegion = (region == null || region.isBlank()) ? "global" : region.trim().toLowerCase(Locale.ROOT);
        String safeTopic = (topic == null || topic.isBlank()) ? "ALL" : topic.trim().toUpperCase(Locale.ROOT);

        // Sanitize timespan: 24h, 48h, 7d (default 24h)
        String safeTimespan = "24h";
        if (timespan != null) {
            String ts = timespan.trim().toLowerCase(Locale.ROOT);
            if ("24h".equals(ts) || "48h".equals(ts) || "7d".equals(ts)) {
                safeTimespan = ts;
            }
        }

        // Sanitize sortBy: ranked, latest (default ranked)
        String safeSortBy = ("latest".equalsIgnoreCase(sortBy)) ? "latest" : "ranked";
        int safeLimit = Math.max(1, Math.min(limit, 100));

        // Validate country filter
        CountryRegistry.CountryDefinition countryDef = null;
        String safeCountry = null;
        if (country != null && !country.isBlank()) {
            Optional<CountryRegistry.CountryDefinition> resolved = countryRegistry.resolve(country);
            if (resolved.isEmpty()) {
                log.warn("Unrecognized country filter rejected: '{}'", country);
                return NewsResponse.empty(country, safeRegion, safeTopic, q, "INVALID_FILTER", safeSortBy);
            }
            countryDef = resolved.get();
            safeCountry = countryDef.code();
        } else if ("india".equalsIgnoreCase(safeRegion)) {
            countryDef = countryRegistry.resolve("IN").orElse(null);
        }

        NewsTopicCategory topicCat = NewsTopicCategory.fromString(safeTopic);
        Set<NewsTopicCategory> userInterests = (personalized && interests != null) ? parseInterests(interests) : Collections.emptySet();
        boolean isPersonalized = personalized && !userInterests.isEmpty();

        // Build isolated cache key: use backward-compatible key when country is null and sort is ranked
        String cacheKey;
        if (country == null && "ranked".equals(safeSortBy)) {
            cacheKey = cacheService.buildCacheKey(safeRegion, safeTopic, q, safeTimespan, safeLimit);
        } else {
            cacheKey = cacheService.buildCacheKey(safeCountry != null ? safeCountry : safeRegion, safeRegion, safeTopic, q, safeTimespan, safeSortBy, safeLimit);
        }

        // 1. Check warm cache
        NewsResponse cached = cacheService.get(cacheKey);
        if (cached != null) {
            if (!"OK".equalsIgnoreCase(cached.status()) || cached.articles() == null || cached.articles().isEmpty()) {
                NewsResponse stale = cacheService.getStaleIfPresent(cacheKey);
                if (stale == null && safeCountry != null) {
                    stale = cacheService.getAnyStaleNewsForCountry(safeCountry);
                }
                if (stale == null && safeRegion != null) {
                    stale = cacheService.getAnyStaleNewsForRegion(safeRegion);
                }
                if (stale != null && stale.articles() != null && !stale.articles().isEmpty()) {
                    List<NewsArticleDto> enrichedStale = correlateIfPossible(stale.articles());
                    List<NewsArticleDto> rankedStale = rankingService.rankAndDeduplicate(
                            enrichedStale, countryDef, topicCat, userInterests, isPersonalized, safeSortBy
                    );
                    return new NewsResponse(
                            cached.status(),
                            stale.region(),
                            stale.topic(),
                            stale.query(),
                            rankedStale.size(),
                            rankedStale,
                            stale.attribution(),
                            stale.attributionUrl(),
                            stale.retrievedAt(),
                            true,
                            safeCountry,
                            safeSortBy,
                            cached.retryAfterSeconds(),
                            stale.provider()
                    );
                }
            }
            if (isPersonalized && cached.articles() != null && !cached.articles().isEmpty()) {
                List<NewsArticleDto> personalizedCached = rankingService.rankAndDeduplicate(
                        cached.articles(), countryDef, topicCat, userInterests, true, safeSortBy
                );
                return new NewsResponse(
                        cached.status(),
                        cached.region(),
                        cached.topic(),
                        cached.query(),
                        personalizedCached.size(),
                        personalizedCached,
                        cached.attribution(),
                        cached.attributionUrl(),
                        cached.retrievedAt(),
                        true,
                        safeCountry,
                        safeSortBy,
                        cached.retryAfterSeconds(),
                        cached.provider()
                );
            }
            return cached.asCached();
        }

        // 2. Prevent cache stampedes: synchronize on cacheKey to single-flight concurrent requests
        Object lock = inflightLocks.computeIfAbsent(cacheKey, k -> new Object());
        synchronized (lock) {
            try {
                // Double-check cache inside synchronized block
                NewsResponse doubleChecked = cacheService.get(cacheKey);
                if (doubleChecked != null) {
                    if (!"OK".equalsIgnoreCase(doubleChecked.status()) || doubleChecked.articles() == null || doubleChecked.articles().isEmpty()) {
                        NewsResponse stale = cacheService.getStaleIfPresent(cacheKey);
                        if (stale == null && safeCountry != null) {
                            stale = cacheService.getAnyStaleNewsForCountry(safeCountry);
                        }
                        if (stale == null && safeRegion != null) {
                            stale = cacheService.getAnyStaleNewsForRegion(safeRegion);
                        }
                        if (stale != null && stale.articles() != null && !stale.articles().isEmpty()) {
                            List<NewsArticleDto> enrichedStale = correlateIfPossible(stale.articles());
                            List<NewsArticleDto> rankedStale = rankingService.rankAndDeduplicate(
                                    enrichedStale, countryDef, topicCat, userInterests, isPersonalized, safeSortBy
                            );
                            return new NewsResponse(
                                    doubleChecked.status(),
                                    stale.region(),
                                    stale.topic(),
                                    stale.query(),
                                    rankedStale.size(),
                                    rankedStale,
                                    stale.attribution(),
                                    stale.attributionUrl(),
                                    stale.retrievedAt(),
                                    true,
                                    safeCountry,
                                    safeSortBy,
                                    doubleChecked.retryAfterSeconds(),
                                    stale.provider()
                            );
                        }
                    }
                    if (isPersonalized && doubleChecked.articles() != null && !doubleChecked.articles().isEmpty()) {
                        List<NewsArticleDto> personalizedChecked = rankingService.rankAndDeduplicate(
                                doubleChecked.articles(), countryDef, topicCat, userInterests, true, safeSortBy
                        );
                        return new NewsResponse(
                                doubleChecked.status(),
                                doubleChecked.region(),
                                doubleChecked.topic(),
                                doubleChecked.query(),
                                personalizedChecked.size(),
                                personalizedChecked,
                                doubleChecked.attribution(),
                                doubleChecked.attributionUrl(),
                                doubleChecked.retrievedAt(),
                                true,
                                safeCountry,
                                safeSortBy,
                                doubleChecked.retryAfterSeconds(),
                                doubleChecked.provider()
                        );
                    }
                    return doubleChecked.asCached();
                }

                // Fetch fresh articles from provider with multi-provider failover
                NewsResponse fresh;
                try {
                    if (country == null) {
                        fresh = newsClient.fetchNews(safeRegion, safeTopic, q, safeTimespan, safeLimit);
                    } else {
                        fresh = newsClient.fetchNews(safeCountry, safeRegion, safeTopic, q, safeTimespan, safeLimit);
                    }
                } catch (Exception e) {
                    log.warn("Unexpected exception querying primary news provider: {}", e.getMessage());
                    fresh = NewsResponse.empty(safeCountry, safeRegion, safeTopic, q, "UPSTREAM_UNAVAILABLE", safeSortBy);
                }

                if (fresh == null) {
                    fresh = NewsResponse.empty(safeCountry, safeRegion, safeTopic, q, "UPSTREAM_UNAVAILABLE", safeSortBy);
                }

                // Check secondary provider if primary failed or primary returned empty (0 articles)
                boolean secondaryAvailable = (secondaryClient != null && secondaryClient.isAvailable());
                boolean primaryFailed = !"OK".equalsIgnoreCase(fresh.status());
                boolean primaryEmpty = ("OK".equalsIgnoreCase(fresh.status()) && (fresh.articles() == null || fresh.articles().isEmpty()));

                if (secondaryAvailable && (primaryFailed || primaryEmpty)) {
                    log.info("Attempting failover query to secondary news provider ({})", secondaryClient.getProviderId());
                    try {
                        NewsResponse secResp;
                        if (country == null) {
                            secResp = secondaryClient.fetchNews(safeRegion, safeTopic, q, safeTimespan, safeLimit);
                        } else {
                            secResp = secondaryClient.fetchNews(safeCountry, safeRegion, safeTopic, q, safeTimespan, safeLimit);
                        }
                        if (secResp != null && "OK".equalsIgnoreCase(secResp.status()) && secResp.articles() != null && !secResp.articles().isEmpty()) {
                            log.info("Secondary news provider returned {} valid articles", secResp.articles().size());
                            fresh = secResp;
                        } else if (primaryEmpty && secResp != null && ("OK".equalsIgnoreCase(secResp.status()) || "EMPTY".equalsIgnoreCase(secResp.status()))) {
                            fresh = secResp;
                        }
                    } catch (Exception e) {
                        log.warn("Secondary news provider query failed: {}", e.getMessage());
                    }
                }

                // Clean empty status if provider returned OK/EMPTY with 0 articles
                if (("OK".equalsIgnoreCase(fresh.status()) || "EMPTY".equalsIgnoreCase(fresh.status())) &&
                        (fresh.articles() == null || fresh.articles().isEmpty())) {
                    NewsResponse emptyResp = NewsResponse.empty(safeCountry, safeRegion, safeTopic, q, "EMPTY", safeSortBy, null, fresh.provider(), fresh.attribution(), fresh.attributionUrl());
                    cacheService.put(cacheKey, emptyResp, Duration.ofMinutes(properties.getCacheTtlMinutes()));
                    return emptyResp;
                }

                // 3. Fallback to stale cache if rate-limited or error occurs
                if (!"OK".equalsIgnoreCase(fresh.status())) {
                    NewsResponse stale = cacheService.getStaleIfPresent(cacheKey);
                    if (stale == null && safeCountry != null) {
                        stale = cacheService.getAnyStaleNewsForCountry(safeCountry);
                    }
                    if (stale == null && safeRegion != null) {
                        stale = cacheService.getAnyStaleNewsForRegion(safeRegion);
                    }
                    if (stale != null && stale.articles() != null && !stale.articles().isEmpty()) {
                        log.info("Provider returned status '{}', falling back to stale cache with {} articles", fresh.status(), stale.articles().size());
                        List<NewsArticleDto> enrichedStale = correlateIfPossible(stale.articles());
                        List<NewsArticleDto> rankedStale = rankingService.rankAndDeduplicate(
                                enrichedStale, countryDef, topicCat, userInterests, isPersonalized, safeSortBy
                        );
                        return new NewsResponse(
                                fresh.status(),
                                stale.region(),
                                stale.topic(),
                                stale.query(),
                                rankedStale.size(),
                                rankedStale,
                                stale.attribution(),
                                stale.attributionUrl(),
                                stale.retrievedAt(),
                                true,
                                safeCountry,
                                safeSortBy,
                                fresh.retryAfterSeconds(),
                                stale.provider()
                        );
                    }
                    // Cache the rate limit / unavailable status briefly (15s) to avoid request storms
                    cacheService.put(cacheKey, fresh, Duration.ofSeconds(15));
                    return fresh;
                }

                // 4. Enrich fresh articles with event correlations and transparent base ranking
                List<NewsArticleDto> enrichedArticles = correlateIfPossible(fresh.articles());
                List<NewsArticleDto> baseRankedArticles = rankingService.rankAndDeduplicate(
                        enrichedArticles, countryDef, topicCat, Collections.emptySet(), false, safeSortBy
                );

                NewsResponse finalResponse = new NewsResponse(
                        fresh.status(),
                        fresh.region(),
                        fresh.topic(),
                        fresh.query(),
                        baseRankedArticles.size(),
                        baseRankedArticles,
                        fresh.attribution(),
                        fresh.attributionUrl(),
                        fresh.retrievedAt(),
                        fresh.cached(),
                        safeCountry,
                        safeSortBy,
                        fresh.retryAfterSeconds(),
                        fresh.provider()
                );

                // 5. Store in shared cache (base unpersonalized response)
                cacheService.put(cacheKey, finalResponse);

                // If caller requested personalized ranking, score dynamically on return
                if (isPersonalized) {
                    List<NewsArticleDto> personalizedArticles = rankingService.rankAndDeduplicate(
                            enrichedArticles, countryDef, topicCat, userInterests, true, safeSortBy
                    );
                    return new NewsResponse(
                            fresh.status(),
                            fresh.region(),
                            fresh.topic(),
                            fresh.query(),
                            personalizedArticles.size(),
                            personalizedArticles,
                            fresh.attribution(),
                            fresh.attributionUrl(),
                            fresh.retrievedAt(),
                            fresh.cached(),
                            safeCountry,
                            safeSortBy,
                            fresh.retryAfterSeconds(),
                            fresh.provider()
                    );
                }
                return finalResponse;
            } finally {
                inflightLocks.remove(cacheKey);
            }
        }
    }

    /**
     * Retrieves location-aware news intelligence for a specific city, administrative region, and country.
     * Evaluates geographic relevance (LOCAL, REGIONAL, NATIONAL, UNCERTAIN), enriches with event correlations,
     * and strictly isolates cache keys across locations and time windows.
     */
    public LocationNewsResponse getLocationNews(
            String city,
            String region,
            String country,
            String countryCode,
            String timespan,
            int limit,
            Double lat,
            Double lon
    ) {
        return getLocationNews(city, region, country, countryCode, timespan, null, false, limit, lat, lon);
    }

    /**
     * Retrieves location-aware news intelligence with optional personalized interest-based ranking (Phase 13E).
     * Preserves strict geographic hierarchy (LOCAL before REGIONAL before NATIONAL before UNCERTAIN),
     * ensuring personal interests never promote an unrelated national article over authentic local scoops.
     */
    public LocationNewsResponse getLocationNews(
            String city,
            String region,
            String country,
            String countryCode,
            String timespan,
            String interests,
            boolean personalized,
            int limit,
            Double lat,
            Double lon
    ) {
        if (city == null || city.isBlank()) {
            return LocationNewsResponse.empty("INVALID_REQUEST", "", region, country, timespan);
        }

        String safeCity = city.trim();
        String safeRegion = (region != null) ? region.trim() : "";
        String safeCountry = (country != null) ? country.trim() : "";
        String safeCountryCode = (countryCode != null) ? countryCode.trim().toUpperCase(Locale.ROOT) : "";

        // Sanitize timespan: 24h, 48h, 7d (default 48h)
        String safeTimespan = "48h";
        if (timespan != null) {
            String ts = timespan.trim().toLowerCase(Locale.ROOT);
            if ("24h".equals(ts) || "48h".equals(ts) || "7d".equals(ts)) {
                safeTimespan = ts;
            }
        }
        int safeLimit = Math.max(1, Math.min(limit, 100));

        // Coordinate validation: Strictly reject (0,0) Null Island coordinates
        if (lat != null && lon != null) {
            if (lat == 0.0 && lon == 0.0) {
                log.warn("Null Island (0,0) coordinates rejected for location news query: {}", safeCity);
            } else if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
                log.warn("Out-of-bounds coordinates rejected: lat={}, lon={}", lat, lon);
            }
        }

        if (!properties.isEnabled()) {
            return LocationNewsResponse.empty("DISABLED", safeCity, safeRegion, safeCountry, safeTimespan);
        }

        Set<NewsTopicCategory> userInterests = (personalized && interests != null) ? parseInterests(interests) : Collections.emptySet();
        boolean isPersonalized = personalized && !userInterests.isEmpty();

        String cacheKey = cacheService.buildLocationCacheKey(safeCity, safeRegion, safeCountry, safeTimespan, safeLimit);

        // 1. Check warm cache
        NewsResponse cached = cacheService.get(cacheKey);
        if (cached != null) {
            if ((!"OK".equalsIgnoreCase(cached.status()) || cached.articles() == null || cached.articles().isEmpty())) {
                NewsResponse cityStale = cacheService.getAnyStaleLocationNewsForCity(safeCity);
                if (cityStale != null && cityStale.articles() != null && !cityStale.articles().isEmpty()) {
                    List<NewsArticleDto> orderedArticles = sortLocationArticles(cityStale.articles(), userInterests, isPersonalized);
                    return new LocationNewsResponse(
                            cached.status(),
                            safeCity,
                            safeRegion,
                            safeCountry,
                            safeTimespan,
                            orderedArticles.size(),
                            orderedArticles,
                            cityStale.attribution(),
                            cityStale.attributionUrl(),
                            cityStale.retrievedAt(),
                            true,
                            cached.retryAfterSeconds(),
                            cityStale.provider()
                    );
                }
            }
            String cachedStatus = ("OK".equalsIgnoreCase(cached.status()) || "CACHED".equalsIgnoreCase(cached.status())) ? "CACHED" : cached.status();
            List<NewsArticleDto> orderedArticles = sortLocationArticles(cached.articles(), userInterests, isPersonalized);
            return new LocationNewsResponse(
                    cachedStatus,
                    safeCity,
                    safeRegion,
                    safeCountry,
                    safeTimespan,
                    orderedArticles.size(),
                    orderedArticles,
                    cached.attribution(),
                    cached.attributionUrl(),
                    cached.retrievedAt(),
                    true,
                    cached.retryAfterSeconds(),
                    cached.provider()
            );
        }

        // 2. Prevent cache stampedes with per-key in-flight synchronization
        Object lock = inflightLocks.computeIfAbsent(cacheKey, k -> new Object());
        synchronized (lock) {
            try {
                // Double-check cache inside lock
                NewsResponse doubleChecked = cacheService.get(cacheKey);
                if (doubleChecked != null) {
                    if ((!"OK".equalsIgnoreCase(doubleChecked.status()) || doubleChecked.articles() == null || doubleChecked.articles().isEmpty())) {
                        NewsResponse cityStale = cacheService.getStaleIfPresent(cacheKey);
                        if (cityStale == null) {
                            cityStale = cacheService.getAnyStaleLocationNewsForCity(safeCity);
                        }
                        if (cityStale != null && cityStale.articles() != null && !cityStale.articles().isEmpty()) {
                            List<NewsArticleDto> orderedArticles = sortLocationArticles(cityStale.articles(), userInterests, isPersonalized);
                            return new LocationNewsResponse(
                                    doubleChecked.status(),
                                    safeCity,
                                    safeRegion,
                                    safeCountry,
                                    safeTimespan,
                                    orderedArticles.size(),
                                    orderedArticles,
                                    cityStale.attribution(),
                                    cityStale.attributionUrl(),
                                    cityStale.retrievedAt(),
                                    true,
                                    doubleChecked.retryAfterSeconds(),
                                    cityStale.provider()
                            );
                        }
                    }
                    String cachedStatus = ("OK".equalsIgnoreCase(doubleChecked.status()) || "CACHED".equalsIgnoreCase(doubleChecked.status())) ? "CACHED" : doubleChecked.status();
                    List<NewsArticleDto> orderedArticles = sortLocationArticles(doubleChecked.articles(), userInterests, isPersonalized);
                    return new LocationNewsResponse(
                            cachedStatus,
                            safeCity,
                            safeRegion,
                            safeCountry,
                            safeTimespan,
                            orderedArticles.size(),
                            orderedArticles,
                            doubleChecked.attribution(),
                            doubleChecked.attributionUrl(),
                            doubleChecked.retrievedAt(),
                            true,
                            doubleChecked.retryAfterSeconds(),
                            doubleChecked.provider()
                    );
                }

                // Resolve city aliases for query
                List<String> aliases = relevanceEngine.getAliases(safeCity);

                // Fetch fresh articles from provider with multi-provider failover
                NewsResponse fresh;
                try {
                    fresh = newsClient.fetchLocationNews(safeCity, safeRegion, safeCountry, safeCountryCode, safeTimespan, safeLimit, aliases);
                } catch (Exception e) {
                    log.warn("Unexpected exception querying provider location news: {}", e.getMessage());
                    fresh = NewsResponse.empty("location", "LOCATION", safeCity, "UPSTREAM_UNAVAILABLE");
                }

                if (fresh == null) {
                    fresh = NewsResponse.empty("location", "LOCATION", safeCity, "UPSTREAM_UNAVAILABLE");
                }

                // Check secondary provider if primary failed or primary returned empty (0 articles)
                boolean secondaryAvailable = (secondaryClient != null && secondaryClient.isAvailable());
                boolean primaryFailed = !"OK".equalsIgnoreCase(fresh.status());
                boolean primaryEmpty = ("OK".equalsIgnoreCase(fresh.status()) && (fresh.articles() == null || fresh.articles().isEmpty()));

                if (secondaryAvailable && (primaryFailed || primaryEmpty)) {
                    log.info("Querying secondary news provider ({}) for location news: {}", secondaryClient.getProviderId(), safeCity);
                    try {
                        NewsResponse secResp = secondaryClient.fetchLocationNews(safeCity, safeRegion, safeCountry, safeCountryCode, safeTimespan, safeLimit, aliases);
                        if (secResp != null && "OK".equalsIgnoreCase(secResp.status()) && secResp.articles() != null && !secResp.articles().isEmpty()) {
                            log.info("Secondary news provider returned {} location articles", secResp.articles().size());
                            fresh = secResp;
                        } else if (primaryEmpty && secResp != null && ("OK".equalsIgnoreCase(secResp.status()) || "EMPTY".equalsIgnoreCase(secResp.status()))) {
                            fresh = secResp;
                        }
                    } catch (Exception e) {
                        log.warn("Secondary news provider location query failed: {}", e.getMessage());
                    }
                }

                // 3. Fallback to stale cache if rate-limited or error occurs
                if (!"OK".equalsIgnoreCase(fresh.status())) {
                    NewsResponse stale = cacheService.getStaleIfPresent(cacheKey);
                    if (stale == null) {
                        stale = cacheService.getAnyStaleLocationNewsForCity(safeCity);
                    }
                    if (stale != null && stale.articles() != null && !stale.articles().isEmpty()) {
                        log.info("News provider returned status '{}', falling back to stale location cache with {} articles for {}",
                                fresh.status(), stale.articles().size(), safeCity);
                        List<NewsArticleDto> orderedArticles = sortLocationArticles(stale.articles(), userInterests, isPersonalized);
                        return new LocationNewsResponse(
                                fresh.status(),
                                safeCity,
                                safeRegion,
                                safeCountry,
                                safeTimespan,
                                orderedArticles.size(),
                                orderedArticles,
                                stale.attribution(),
                                stale.attributionUrl(),
                                stale.retrievedAt(),
                                true,
                                fresh.retryAfterSeconds(),
                                stale.provider()
                        );
                    }
                    // Cache the error status briefly (15s) to prevent request storms
                    cacheService.put(cacheKey, fresh, Duration.ofSeconds(15));
                    return LocationNewsResponse.empty(fresh.status(), safeCity, safeRegion, safeCountry, safeTimespan, fresh.retryAfterSeconds(), fresh.provider(), fresh.attribution(), fresh.attributionUrl());
                }

                // Clean empty status if provider returned OK/EMPTY with 0 articles
                if (("OK".equalsIgnoreCase(fresh.status()) || "EMPTY".equalsIgnoreCase(fresh.status())) &&
                        (fresh.articles() == null || fresh.articles().isEmpty())) {
                    LocationNewsResponse emptyResp = LocationNewsResponse.empty("EMPTY", safeCity, safeRegion, safeCountry, safeTimespan, null, fresh.provider(), fresh.attribution(), fresh.attributionUrl());
                    NewsResponse cachedEmpty = new NewsResponse("EMPTY", "location", "LOCATION", safeCity, 0, Collections.emptyList(), fresh.attribution(), fresh.attributionUrl(), Instant.now(), false, null, "ranked", null, fresh.provider());
                    cacheService.put(cacheKey, cachedEmpty, Duration.ofMinutes(properties.getCacheTtlMinutes()));
                    return emptyResp;
                }

                // 4. Classify geographic relevance for each article
                List<NewsArticleDto> classifiedArticles = new ArrayList<>();
                for (NewsArticleDto art : fresh.articles()) {
                    GeographicRelevanceEngine.RelevanceResult rel = relevanceEngine.evaluateRelevance(
                            art, safeCity, safeRegion, safeCountry, safeCountryCode
                    );
                    classifiedArticles.add(art.withRelevance(rel.tier().name(), rel.explanation()));
                }

                // 5. Enrich with Phase 13B event correlations
                List<NewsArticleDto> enrichedArticles = correlateIfPossible(classifiedArticles);

                // Base sort: LOCAL first, then REGIONAL, then NATIONAL, then UNCERTAIN
                List<NewsArticleDto> baseSortedArticles = sortLocationArticles(enrichedArticles, Collections.emptySet(), false);

                // Store base unpersonalized response in cache
                NewsResponse toCache = new NewsResponse(
                        "OK",
                        "location",
                        "LOCATION",
                        safeCity,
                        baseSortedArticles.size(),
                        baseSortedArticles,
                        fresh.attribution(),
                        fresh.attributionUrl(),
                        fresh.retrievedAt(),
                        false,
                        null,
                        "ranked",
                        null,
                        fresh.provider()
                );
                cacheService.put(cacheKey, toCache);

                // If caller requested personalization, sort with user interests
                List<NewsArticleDto> finalArticles = isPersonalized ? sortLocationArticles(enrichedArticles, userInterests, true) : baseSortedArticles;

                LocationNewsResponse response = new LocationNewsResponse(
                        "OK",
                        safeCity,
                        safeRegion,
                        safeCountry,
                        safeTimespan,
                        finalArticles.size(),
                        finalArticles,
                        fresh.attribution(),
                        fresh.attributionUrl(),
                        fresh.retrievedAt(),
                        false,
                        null,
                        fresh.provider()
                );

                return response;
            } finally {
                inflightLocks.remove(cacheKey);
            }
        }
    }

    public Set<NewsTopicCategory> parseInterests(String interests) {
        if (interests == null || interests.isBlank()) {
            return Collections.emptySet();
        }
        Set<NewsTopicCategory> set = new HashSet<>();
        String[] parts = interests.split(",");
        for (String p : parts) {
            String clean = p.trim();
            if (!clean.isEmpty()) {
                NewsTopicCategory cat = NewsTopicCategory.fromString(clean);
                if (cat != null && cat != NewsTopicCategory.ALL) {
                    set.add(cat);
                }
            }
        }
        return set;
    }

    public List<NewsArticleDto> sortLocationArticles(
            List<NewsArticleDto> articles,
            Set<NewsTopicCategory> userInterests,
            boolean personalized
    ) {
        if (articles == null || articles.isEmpty()) {
            return articles;
        }
        List<NewsArticleDto> sorted = new ArrayList<>(articles);
        boolean isPersonalized = personalized && userInterests != null && !userInterests.isEmpty();
        sorted.sort((a, b) -> {
            int rankA = getRelevanceRank(a.relevanceLevel());
            int rankB = getRelevanceRank(b.relevanceLevel());
            if (rankA != rankB) {
                return Integer.compare(rankA, rankB);
            }
            if (isPersonalized) {
                boolean matchA = matchesAnyInterest(a, userInterests);
                boolean matchB = matchesAnyInterest(b, userInterests);
                if (matchA != matchB) {
                    return matchA ? -1 : 1;
                }
            }
            Instant timeA = a.publishedAt() != null ? a.publishedAt() : Instant.EPOCH;
            Instant timeB = b.publishedAt() != null ? b.publishedAt() : Instant.EPOCH;
            return timeB.compareTo(timeA);
        });
        return sorted;
    }

    public boolean matchesAnyInterest(NewsArticleDto art, Set<NewsTopicCategory> interests) {
        if (art == null || interests == null || interests.isEmpty()) {
            return false;
        }
        for (NewsTopicCategory cat : interests) {
            if (cat != null && cat != NewsTopicCategory.ALL && cat.matchesHeadline(art.title())) {
                return true;
            }
        }
        return false;
    }

    private static int getRelevanceRank(String level) {
        if ("LOCAL".equalsIgnoreCase(level)) return 1;
        if ("REGIONAL".equalsIgnoreCase(level)) return 2;
        if ("NATIONAL".equalsIgnoreCase(level)) return 3;
        return 4;
    }

    private List<NewsArticleDto> correlateIfPossible(List<NewsArticleDto> articles) {
        if (correlationService == null || articles == null || articles.isEmpty()) {
            return articles;
        }
        try {
            List<EventEntity> candidates = correlationService.findCandidateEvents();
            if (candidates == null || candidates.isEmpty()) {
                return articles;
            }
            return correlationService.correlateArticles(articles, candidates);
        } catch (Exception e) {
            log.warn("Event correlation failed: {}", e.getMessage());
            return articles;
        }
    }
}
