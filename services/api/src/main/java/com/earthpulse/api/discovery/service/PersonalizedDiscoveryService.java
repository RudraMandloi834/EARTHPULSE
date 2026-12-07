package com.earthpulse.api.discovery.service;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator.ValidatedPreferences;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine.CandidateArticle;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine.DiscoveryFilterCriteria;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine.RankedDiscoveryResult;
import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.intelligence.dto.ClusterSummaryDto;
import com.earthpulse.api.intelligence.entity.EventCorroborationSnapshotEntity;
import com.earthpulse.api.intelligence.repository.EventCorroborationSnapshotRepository;
import com.earthpulse.api.intelligence.service.EventIntelligenceService;
import com.earthpulse.api.intelligence.service.PublisherReliabilityEngine;
import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.NewsCacheService;
import com.earthpulse.api.news.service.NewsCorrelationService;
import com.earthpulse.api.news.service.NewsService;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ArticlesProcessedEvent;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Orchestrates Phase 13N Personalized News Discovery & Relevance Engine.
 *
 * Cache Isolation Guarantee:
 * - The internal candidate pool cache stores strictly neutral, unpersonalized CandidateArticle records
 *   keyed exclusively by objective temporal/geographic scope (timeRange + country + topic + query).
 * - User preferences, interests, preferred categories, and preferred locations are NEVER included in
 *   shared cache keys and never persisted server-side.
 * - Personalized scoring and relevance explanation computation runs dynamically per caller over immutable candidates.
 */
@Service
public class PersonalizedDiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(PersonalizedDiscoveryService.class);
    private static final Duration CANDIDATE_CACHE_TTL = Duration.ofMinutes(2);

    private final ProcessedArticleRepository processedArticleRepository;
    private final NewsService newsService;
    private final NewsCacheService newsCacheService;
    private final EventIntelligenceService eventIntelligenceService;
    private final EventCorroborationSnapshotRepository snapshotRepository;
    private final NewsCorrelationService correlationService;
    private final PublisherReliabilityEngine reliabilityEngine;
    private final PersonalizedPreferenceValidator preferenceValidator;
    private final PersonalizedRelevanceEngine relevanceEngine;
    private final CountryRegistry countryRegistry;
    private final ObjectMapper objectMapper;

    // Neutral shared candidate pool cache (strictly zero user preference data!)
    private record NeutralCandidateCacheEntry(List<CandidateArticle> candidates, Instant cachedAt) {}
    private final Map<String, NeutralCandidateCacheEntry> candidateCache = new ConcurrentHashMap<>();
    private volatile long lastObservedProcessedCount = -1L;
    private volatile Instant lastObservedProcessedAt = null;
    private volatile Instant lastWatermarkCheckAt = Instant.EPOCH;
    private static final Duration CROSS_PROCESS_WATERMARK_INTERVAL = Duration.ofSeconds(5);

    public PersonalizedDiscoveryService(
            ProcessedArticleRepository processedArticleRepository,
            NewsService newsService,
            EventIntelligenceService eventIntelligenceService,
            NewsCorrelationService correlationService,
            PublisherReliabilityEngine reliabilityEngine,
            PersonalizedPreferenceValidator preferenceValidator,
            PersonalizedRelevanceEngine relevanceEngine,
            CountryRegistry countryRegistry,
            ObjectMapper objectMapper
    ) {
        this(processedArticleRepository, newsService, null, eventIntelligenceService, null,
                correlationService, reliabilityEngine, preferenceValidator, relevanceEngine, countryRegistry, objectMapper);
    }

    @Autowired
    public PersonalizedDiscoveryService(
            @Autowired(required = false) ProcessedArticleRepository processedArticleRepository,
            @Autowired(required = false) NewsService newsService,
            @Autowired(required = false) NewsCacheService newsCacheService,
            @Autowired(required = false) EventIntelligenceService eventIntelligenceService,
            @Autowired(required = false) EventCorroborationSnapshotRepository snapshotRepository,
            @Autowired(required = false) NewsCorrelationService correlationService,
            @Autowired(required = false) PublisherReliabilityEngine reliabilityEngine,
            PersonalizedPreferenceValidator preferenceValidator,
            PersonalizedRelevanceEngine relevanceEngine,
            CountryRegistry countryRegistry,
            @Autowired(required = false) ObjectMapper objectMapper
    ) {
        this.processedArticleRepository = processedArticleRepository;
        this.newsService = newsService;
        this.newsCacheService = newsCacheService;
        this.eventIntelligenceService = eventIntelligenceService;
        this.snapshotRepository = snapshotRepository;
        this.correlationService = correlationService;
        this.reliabilityEngine = reliabilityEngine;
        this.preferenceValidator = preferenceValidator;
        this.relevanceEngine = relevanceEngine;
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
        this.objectMapper = (objectMapper != null) ? objectMapper : new ObjectMapper();
    }

    /**
     * Discovers and ranks relevant news articles and events for a stateless preference request.
     */
    @Transactional(readOnly = true)
    public PersonalizedFeedResponse discoverFeed(PersonalizedDiscoveryRequest req) {
        PersonalizedDiscoveryRequest safeReq = (req != null)
                ? req
                : new PersonalizedDiscoveryRequest(
                        null, null, null, null, null, null, null, null, null, null,
                        "7d", null, null, null, "ranked", "top_stories", true, true, null, null, 0, 20
                );

        String safeTimeRange = sanitizeTimeRange(safeReq.timeRange());
        String safeMode = sanitizeMode(safeReq.mode());
        String safeSortBy = "latest".equalsIgnoreCase(safeReq.sortBy()) || "latest".equals(safeMode)
                ? "latest"
                : "ranked";
        int safePage = Math.max(0, safeReq.page() != null ? safeReq.page() : 0);
        int safeSize = Math.min(100, Math.max(1, safeReq.size() != null ? safeReq.size() : 20));
        boolean deduplicate = !Boolean.FALSE.equals(safeReq.deduplicate());
        boolean personalizedFlag = !Boolean.FALSE.equals(safeReq.personalized());

        ValidatedPreferences prefs = preferenceValidator.validate(
                safeReq.interests(),
                safeReq.categories(),
                safeReq.countries(),
                safeReq.regions(),
                safeReq.cities()
        );

        List<String> warnings = new ArrayList<>(prefs.warnings());

        // Validate explicit country filter if supplied
        String safeCountry = null;
        if (safeReq.country() != null && !safeReq.country().isBlank()) {
            Optional<CountryRegistry.CountryDefinition> resolved = countryRegistry.resolve(safeReq.country());
            if (resolved.isEmpty()) {
                return new PersonalizedFeedResponse(
                        "INVALID_FILTER",
                        safeMode,
                        safeSortBy,
                        safeTimeRange,
                        false,
                        "latest".equals(safeSortBy),
                        safePage,
                        safeSize,
                        0,
                        0,
                        true,
                        true,
                        0,
                        Collections.emptyList(),
                        buildPreferencesSummary(prefs, false),
                        List.of("Unrecognized country filter: " + safeReq.country()),
                        PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE,
                        Instant.now()
                );
            }
            safeCountry = resolved.get().code();
        }

        // Validate coordinates if supplied
        Double validLat = null;
        Double validLon = null;
        if (PersonalizedRelevanceEngine.isValidCoordinatePair(safeReq.contextLat(), safeReq.contextLon())) {
            validLat = safeReq.contextLat();
            validLon = safeReq.contextLon();
        } else if (safeReq.contextLat() != null || safeReq.contextLon() != null) {
            warnings.add("Ignored invalid or Null Island context coordinates.");
        }

        String effectiveTopic = (safeReq.topic() != null && !safeReq.topic().isBlank())
                ? safeReq.topic().trim()
                : null;
        String canonicalCategory = PersonalizedRelevanceEngine.canonicalizeCategoryToken(effectiveTopic);

        // Retrieve unpersonalized candidate pool (never cached with user preference keys)
        List<CandidateArticle> neutralCandidates = getNeutralCandidates(
                safeTimeRange, safeCountry, canonicalCategory != null ? canonicalCategory : effectiveTopic, safeReq.q(), safeMode, safeSortBy
        );

        DiscoveryFilterCriteria criteria = new DiscoveryFilterCriteria(
                safeCountry,
                safeReq.region(),
                safeReq.city(),
                effectiveTopic,
                safeReq.q(),
                safeReq.minCorroboration(),
                safeReq.breakingOnly(),
                safeReq.developingOnly(),
                safeSortBy,
                safeMode,
                personalizedFlag,
                deduplicate,
                validLat,
                validLon
        );

        RankedDiscoveryResult ranked = relevanceEngine.evaluateAndRank(
                neutralCandidates, prefs, criteria, Instant.now()
        );

        PagedResponse<PersonalizedArticleDto> paged = PagedResponse.of(ranked.items(), safePage, safeSize);

        return new PersonalizedFeedResponse(
                paged.content().isEmpty() ? "EMPTY" : "OK",
                safeMode,
                safeSortBy,
                safeTimeRange,
                ranked.personalizationApplied(),
                ranked.chronologicalOrderPreserved(),
                paged.page(),
                paged.size(),
                paged.totalElements(),
                paged.totalPages(),
                paged.isFirst(),
                paged.isLast(),
                ranked.deduplicatedCount(),
                paged.content(),
                buildPreferencesSummary(prefs, ranked.personalizationApplied()),
                Collections.unmodifiableList(warnings),
                PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE,
                Instant.now()
        );
    }

    /**
     * Queries first-party PostgreSQL + PostGIS processed articles for a specific selected
     * location (city, optional region/country, optional verified coordinates) and ranks strictly
     * LOCAL &gt; REGIONAL &gt; NATIONAL without GDELT fallback or synthetic news.
     */
    @Transactional(readOnly = true)
    public PersonalizedFeedResponse discoverLocationFeed(
            String city,
            String region,
            String country,
            String countryCode,
            Double lat,
            Double lon,
            Double radiusKm,
            String timeRange,
            String topicOrCategory,
            List<String> interests,
            boolean personalized,
            int page,
            int size
    ) {
        String safeTimeRange = sanitizeTimeRange(timeRange != null ? timeRange : "48h");
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));

        if (city == null || city.isBlank()) {
            ValidatedPreferences emptyPrefs = preferenceValidator.validate(interests, null, null, null, null);
            return new PersonalizedFeedResponse(
                    "INVALID_FILTER", "geographic", "ranked", safeTimeRange,
                    false, false, safePage, safeSize, 0, 0, true, true, 0,
                    Collections.emptyList(), buildPreferencesSummary(emptyPrefs, false),
                    List.of("Selected location name cannot be blank."),
                    PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE, Instant.now()
            );
        }

        String cleanCity = city.trim();
        String cleanRegion = (region != null && !region.isBlank()) ? region.trim() : null;
        ValidatedPreferences prefs = preferenceValidator.validate(interests, null, null, null, null);
        List<String> warnings = new ArrayList<>(prefs.warnings());

        // Resolve country flexibly (supports ISO-2 codes & country names beyond 24-country preset list)
        String resolvedCountryCode = resolveFlexibleCountryCode(countryCode, country);
        String resolvedCountryName = resolveFlexibleCountryName(country, resolvedCountryCode);

        // Validate coordinates or fall back to verified GeographicKnowledgeRegistry centroids
        Double validLat = null;
        Double validLon = null;
        if (PersonalizedRelevanceEngine.isValidCoordinatePair(lat, lon)) {
            validLat = lat;
            validLon = lon;
        } else if (lat != null || lon != null) {
            warnings.add("Ignored invalid or Null Island location coordinates.");
        }
        if (validLat == null || validLon == null) {
            Optional<com.earthpulse.api.processing.service.GeographicKnowledgeRegistry.GeoPlace> place =
                    relevanceEngine.lookupGeoPlace(cleanCity);
            if (place.isPresent() && PersonalizedRelevanceEngine.isValidCoordinatePair(place.get().latitude(), place.get().longitude())) {
                validLat = place.get().latitude();
                validLon = place.get().longitude();
            }
        }

        double safeRadiusKm = (radiusKm != null && !Double.isNaN(radiusKm) && !Double.isInfinite(radiusKm))
                ? Math.min(500.0, Math.max(10.0, radiusKm))
                : 80.0;

        String cacheCountryKey = (resolvedCountryCode != null)
                ? resolvedCountryCode
                : (resolvedCountryName != null ? resolvedCountryName : "ANY");
        String latBucket = (validLat != null) ? String.format(Locale.ROOT, "%.2f", validLat) : "NA";
        String lonBucket = (validLon != null) ? String.format(Locale.ROOT, "%.2f", validLon) : "NA";
        String neutralKey = String.format("loc:%s:%s:%s:%s:%s:%s:%s",
                safeTimeRange,
                cleanCity.toLowerCase(Locale.ROOT),
                cleanRegion != null ? cleanRegion.toLowerCase(Locale.ROOT) : "NONE",
                cacheCountryKey.toUpperCase(Locale.ROOT),
                latBucket,
                lonBucket,
                topicOrCategory != null ? topicOrCategory.trim().toUpperCase(Locale.ROOT) : "ALL"
        );

        checkCrossProcessWatermark(Instant.now());
        List<CandidateArticle> candidates = getCachedOrAssembleLocationCandidates(
                neutralKey, cleanCity, cleanRegion, resolvedCountryName, resolvedCountryCode,
                validLat, validLon, safeRadiusKm, safeTimeRange
        );

        String effectiveCountryArg = resolvedCountryCode != null ? resolvedCountryCode : resolvedCountryName;
        DiscoveryFilterCriteria criteria = new DiscoveryFilterCriteria(
                effectiveCountryArg,
                cleanRegion,
                cleanCity,
                topicOrCategory,
                null,
                null,
                null,
                null,
                "ranked",
                "geographic",
                personalized,
                true,
                validLat,
                validLon
        );

        RankedDiscoveryResult ranked = relevanceEngine.evaluateAndRank(
                candidates, prefs, criteria, Instant.now()
        );

        PagedResponse<PersonalizedArticleDto> paged = PagedResponse.of(ranked.items(), safePage, safeSize);

        return new PersonalizedFeedResponse(
                paged.content().isEmpty() ? "EMPTY" : "OK",
                "geographic",
                "ranked",
                safeTimeRange,
                ranked.personalizationApplied(),
                ranked.chronologicalOrderPreserved(),
                paged.page(),
                paged.size(),
                paged.totalElements(),
                paged.totalPages(),
                paged.isFirst(),
                paged.isLast(),
                ranked.deduplicatedCount(),
                paged.content(),
                buildPreferencesSummary(prefs, ranked.personalizationApplied()),
                Collections.unmodifiableList(warnings),
                PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE,
                Instant.now()
        );
    }

    private List<CandidateArticle> getCachedOrAssembleLocationCandidates(
            String neutralKey,
            String city,
            String region,
            String countryName,
            String countryCode,
            Double lat,
            Double lon,
            double radiusKm,
            String timeRange
    ) {
        Instant now = Instant.now();
        NeutralCandidateCacheEntry existing = candidateCache.get(neutralKey);
        if (existing != null && Duration.between(existing.cachedAt(), now).compareTo(CANDIDATE_CACHE_TTL) < 0) {
            return existing.candidates();
        }

        List<CandidateArticle> assembled = assembleLocationCandidates(
                city, region, countryName, countryCode, lat, lon, radiusKm, timeRange
        );
        updateWatermarkBaseline(now);
        List<CandidateArticle> immutable = Collections.unmodifiableList(assembled);
        candidateCache.put(neutralKey, new NeutralCandidateCacheEntry(immutable, now));
        return immutable;
    }

    private List<CandidateArticle> assembleLocationCandidates(
            String city,
            String region,
            String countryName,
            String countryCode,
            Double lat,
            Double lon,
            double radiusKm,
            String timeRange
    ) {
        Instant cutoff = resolveCutoffInstant(timeRange);
        if (cutoff == null) {
            cutoff = Instant.now().minus(48, ChronoUnit.HOURS);
        }

        List<ClusterSummaryDto> activeClusters = Collections.emptyList();
        if (eventIntelligenceService != null) {
            try {
                List<ClusterSummaryDto> warm = eventIntelligenceService.getCachedClustersIfAvailable();
                if (warm != null && !warm.isEmpty()) {
                    activeClusters = warm;
                }
            } catch (Exception ignored) {}
        }

        Map<String, EventCorroborationSnapshotEntity> snapshotsByEventId = loadLatestSnapshots();
        List<EventEntity> correlationCandidates = (correlationService != null)
                ? safeFindCorrelationCandidates()
                : Collections.emptyList();

        Map<String, CandidateArticle> byUrl = new LinkedHashMap<>();
        if (processedArticleRepository == null) {
            return Collections.emptyList();
        }

        List<String> aliases = relevanceEngine.getCityAliases(city);
        String cityPattern = "%" + city.toLowerCase(Locale.ROOT) + "%";
        String aliasPattern = null;
        for (String a : aliases) {
            if (!a.equalsIgnoreCase(city)) {
                aliasPattern = "%" + a.toLowerCase(Locale.ROOT) + "%";
                break;
            }
        }
        String regionPattern = (region != null && !region.isBlank() && !region.equalsIgnoreCase(city))
                ? "%" + region.toLowerCase(Locale.ROOT) + "%"
                : null;
        String countryPattern = (countryName != null && !countryName.isBlank())
                ? "%" + countryName.toLowerCase(Locale.ROOT) + "%"
                : null;

        try {
            List<ProcessedArticleEntity> dbArticles = processedArticleRepository.findLocationMatchedWithPublisherAfter(
                    cityPattern, aliasPattern, regionPattern, countryCode, countryPattern, cutoff, PageRequest.of(0, 300)
            );
            for (ProcessedArticleEntity pa : dbArticles) {
                CandidateArticle ca = mapProcessedArticle(pa, activeClusters, snapshotsByEventId, correlationCandidates);
                String key = ca.canonicalUrl() != null ? ca.canonicalUrl().toLowerCase(Locale.ROOT) : ca.id();
                byUrl.putIfAbsent(key, ca);
            }
        } catch (Exception e) {
            log.warn("Failed reading location-matched processed articles for '{}': {}", city, e.getMessage());
        }

        // Spatial PostGIS radius lookup using GiST idx_processed_articles_location
        if (lat != null && lon != null) {
            try {
                List<UUID> spatialIds = processedArticleRepository.findIdsWithinRadiusAfter(
                        lat, lon, radiusKm * 1000.0, cutoff, 150
                );
                if (spatialIds != null && !spatialIds.isEmpty()) {
                    List<ProcessedArticleEntity> spatialArticles = processedArticleRepository.findWithPublisherByIdIn(spatialIds);
                    for (ProcessedArticleEntity pa : spatialArticles) {
                        CandidateArticle ca = mapProcessedArticle(pa, activeClusters, snapshotsByEventId, correlationCandidates);
                        String key = ca.canonicalUrl() != null ? ca.canonicalUrl().toLowerCase(Locale.ROOT) : ca.id();
                        byUrl.putIfAbsent(key, ca);
                    }
                }
            } catch (Exception e) {
                log.debug("PostGIS spatial lookup skipped/unavailable for location '{}': {}", city, e.getMessage());
            }
        }

        return new ArrayList<>(byUrl.values());
    }

    private String resolveFlexibleCountryCode(String countryCode, String countryName) {
        if (countryCode != null && !countryCode.isBlank()) {
            Optional<CountryRegistry.CountryDefinition> reg = countryRegistry.resolve(countryCode);
            if (reg.isPresent()) return reg.get().code();
            String clean = countryCode.trim().toUpperCase(Locale.ROOT);
            if (clean.length() == 2) return clean;
        }
        if (countryName != null && !countryName.isBlank()) {
            Optional<CountryRegistry.CountryDefinition> reg = countryRegistry.resolve(countryName);
            if (reg.isPresent()) return reg.get().code();
            Optional<com.earthpulse.api.processing.service.GeographicKnowledgeRegistry.GeoPlace> geo =
                    relevanceEngine.lookupGeoPlace(countryName);
            if (geo.isPresent() && geo.get().countryCode() != null) {
                return geo.get().countryCode().toUpperCase(Locale.ROOT);
            }
        }
        return null;
    }

    private String resolveFlexibleCountryName(String countryName, String resolvedCode) {
        if (countryName != null && !countryName.isBlank()) {
            return countryName.trim();
        }
        if (resolvedCode != null) {
            Optional<CountryRegistry.CountryDefinition> reg = countryRegistry.resolve(resolvedCode);
            if (reg.isPresent()) return reg.get().name();
            Optional<com.earthpulse.api.processing.service.GeographicKnowledgeRegistry.GeoPlace> geo =
                    relevanceEngine.lookupCountryByCode(resolvedCode);
            if (geo.isPresent()) return geo.get().name();
        }
        return null;
    }

    private void checkCrossProcessWatermark(Instant now) {
        if (processedArticleRepository != null && !candidateCache.isEmpty()
                && Duration.between(lastWatermarkCheckAt, now).compareTo(CROSS_PROCESS_WATERMARK_INTERVAL) >= 0) {
            try {
                long currentCount = processedArticleRepository.count();
                Instant currentLatestProc = processedArticleRepository.findLatestProcessedAt().orElse(null);
                lastWatermarkCheckAt = now;
                boolean countChanged = lastObservedProcessedCount >= 0 && currentCount != lastObservedProcessedCount;
                boolean timestampAdvanced = lastObservedProcessedAt != null && currentLatestProc != null
                        && currentLatestProc.isAfter(lastObservedProcessedAt);
                if (countChanged || timestampAdvanced) {
                    candidateCache.clear();
                    lastObservedProcessedCount = currentCount;
                    lastObservedProcessedAt = currentLatestProc;
                    log.info("Detected cross-process update in processed_articles (count={}, latest={}); evicted candidate cache.",
                            currentCount, currentLatestProc);
                } else {
                    if (lastObservedProcessedCount < 0) lastObservedProcessedCount = currentCount;
                    if (lastObservedProcessedAt == null && currentLatestProc != null) lastObservedProcessedAt = currentLatestProc;
                }
            } catch (Exception ignored) {}
        }
    }

    private void updateWatermarkBaseline(Instant now) {
        if (processedArticleRepository != null && (lastObservedProcessedCount < 0 || lastObservedProcessedAt == null)) {
            try {
                if (lastObservedProcessedCount < 0) lastObservedProcessedCount = processedArticleRepository.count();
                if (lastObservedProcessedAt == null) lastObservedProcessedAt = processedArticleRepository.findLatestProcessedAt().orElse(null);
                lastWatermarkCheckAt = now;
            } catch (Exception ignored) {}
        }
    }

    private Map<String, EventCorroborationSnapshotEntity> loadLatestSnapshots() {
        Map<String, EventCorroborationSnapshotEntity> map = new HashMap<>();
        if (snapshotRepository != null) {
            try {
                for (EventCorroborationSnapshotEntity snap : snapshotRepository
                        .findAllByOrderByCalculatedAtDesc(PageRequest.of(0, 50)).getContent()) {
                    if (snap.getClusterId() != null) {
                        map.put(snap.getClusterId(), snap);
                    }
                }
            } catch (Exception ignored) {}
        }
        return map;
    }

    private List<EventEntity> safeFindCorrelationCandidates() {
        try {
            return correlationService.findCandidateEvents();
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    /**
     * Automatically evicts cached neutral candidate pools when new articles finish processing,
     * ensuring immediate feed visibility without manual cache clearing.
     */
    @EventListener
    public void onArticlesProcessed(ArticlesProcessedEvent event) {
        if (event != null && event.processedCount() > 0) {
            invalidateCache();
            log.info("Auto-evicted first-party discovery cache after processing {} articles.", event.processedCount());
        }
    }

    /**
     * Evicts the neutral candidate pool cache (safe global refresh without user state).
     */
    public void invalidateCache() {
        candidateCache.clear();
    }

    /**
     * Resets the cross-process watermark check timer so the next read verifies the DB count immediately.
     */
    public void forceWatermarkCheckOnNextRead() {
        lastWatermarkCheckAt = Instant.EPOCH;
    }

    /**
     * Returns current size of the neutral candidate cache (used in cache isolation diagnostics/tests).
     */
    public int getNeutralCacheSize() {
        return candidateCache.size();
    }

    /**
     * Returns canonical cache keys present in the neutral candidate cache (for auditability).
     */
    public Set<String> getNeutralCacheKeys() {
        return Collections.unmodifiableSet(new HashSet<>(candidateCache.keySet()));
    }

    /**
     * Builds and caches a strictly neutral candidate pool using ONLY objective scope parameters.
     * NEVER accepts or reads user preferences.
     */
    protected List<CandidateArticle> getNeutralCandidates(
            String timeRange,
            String countryCode,
            String topic,
            String query
    ) {
        return getNeutralCandidates(timeRange, countryCode, topic, query, "top_stories", "ranked");
    }

    protected List<CandidateArticle> getNeutralCandidates(
            String timeRange,
            String countryCode,
            String topic,
            String query,
            String mode,
            String sortBy
    ) {
        String neutralKey = buildNeutralCacheKey(timeRange, countryCode, topic, query, mode, sortBy);
        Instant now = Instant.now();

        // Cross-process DB watermark check (e.g., external GitHub Actions writes to Postgres)
        if (processedArticleRepository != null && !candidateCache.isEmpty()
                && Duration.between(lastWatermarkCheckAt, now).compareTo(CROSS_PROCESS_WATERMARK_INTERVAL) >= 0) {
            try {
                long currentCount = processedArticleRepository.count();
                Instant currentLatestProc = processedArticleRepository.findLatestProcessedAt().orElse(null);
                lastWatermarkCheckAt = now;
                boolean countChanged = lastObservedProcessedCount >= 0 && currentCount != lastObservedProcessedCount;
                boolean timestampAdvanced = lastObservedProcessedAt != null && currentLatestProc != null
                        && currentLatestProc.isAfter(lastObservedProcessedAt);
                if (countChanged || timestampAdvanced) {
                    candidateCache.clear();
                    lastObservedProcessedCount = currentCount;
                    lastObservedProcessedAt = currentLatestProc;
                    log.info("Detected cross-process update in processed_articles (count={}, latest={}); evicted candidate cache.",
                            currentCount, currentLatestProc);
                } else {
                    if (lastObservedProcessedCount < 0) {
                        lastObservedProcessedCount = currentCount;
                    }
                    if (lastObservedProcessedAt == null && currentLatestProc != null) {
                        lastObservedProcessedAt = currentLatestProc;
                    }
                }
            } catch (Exception ignored) {}
        }

        NeutralCandidateCacheEntry existing = candidateCache.get(neutralKey);
        if (existing != null && Duration.between(existing.cachedAt(), now).compareTo(CANDIDATE_CACHE_TTL) < 0) {
            return existing.candidates();
        }

        List<CandidateArticle> assembled = assembleNeutralCandidates(timeRange, countryCode, topic, query);
        if (processedArticleRepository != null && (lastObservedProcessedCount < 0 || lastObservedProcessedAt == null)) {
            try {
                if (lastObservedProcessedCount < 0) {
                    lastObservedProcessedCount = processedArticleRepository.count();
                }
                if (lastObservedProcessedAt == null) {
                    lastObservedProcessedAt = processedArticleRepository.findLatestProcessedAt().orElse(null);
                }
                lastWatermarkCheckAt = now;
            } catch (Exception ignored) {}
        }
        List<CandidateArticle> immutableList = Collections.unmodifiableList(assembled);
        candidateCache.put(neutralKey, new NeutralCandidateCacheEntry(immutableList, now));
        return immutableList;
    }

    public String buildNeutralCacheKey(String timeRange, String countryCode, String topic, String query) {
        return buildNeutralCacheKey(timeRange, countryCode, topic, query, "top_stories", "ranked");
    }

    public String buildNeutralCacheKey(
            String timeRange,
            String countryCode,
            String topic,
            String query,
            String mode,
            String sortBy
    ) {
        String tr = sanitizeTimeRange(timeRange);
        String c = (countryCode == null || countryCode.isBlank()) ? "GLOBAL" : countryCode.trim().toUpperCase(Locale.ROOT);
        String canonicalCat = PersonalizedRelevanceEngine.canonicalizeCategoryToken(topic);
        String t = (canonicalCat != null) ? canonicalCat : ((topic == null || topic.isBlank()) ? "ALL" : topic.trim().toUpperCase(Locale.ROOT));
        String q = (query == null || query.isBlank()) ? "" : query.trim().toLowerCase(Locale.ROOT);
        String m = sanitizeMode(mode);
        String s = "latest".equalsIgnoreCase(sortBy) ? "latest" : "ranked";
        return String.format("neutral:%s:%s:%s:%s:%s:%s", tr, c, t, q, m, s);
    }

    private List<CandidateArticle> assembleNeutralCandidates(
            String timeRange,
            String countryCode,
            String topic,
            String query
    ) {
        Instant cutoff = resolveCutoffInstant(timeRange);
        Map<String, CandidateArticle> byUrl = new LinkedHashMap<>();

        // 1. Read warm intelligence clusters instantaneously without triggering external GDELT rate-limits
        List<ClusterSummaryDto> activeClusters = Collections.emptyList();
        if (eventIntelligenceService != null) {
            try {
                List<ClusterSummaryDto> warm = eventIntelligenceService.getCachedClustersIfAvailable();
                if (warm != null && !warm.isEmpty()) {
                    activeClusters = warm;
                }
            } catch (Exception e) {
                log.debug("Cluster cache read skipped: {}", e.getMessage());
            }
        }

        // Load persisted corroboration snapshots for fast DB enrichment without external calls
        Map<String, EventCorroborationSnapshotEntity> snapshotsByEventId = new HashMap<>();
        if (snapshotRepository != null) {
            try {
                for (EventCorroborationSnapshotEntity snap : snapshotRepository
                        .findAllByOrderByCalculatedAtDesc(PageRequest.of(0, 50)).getContent()) {
                    if (snap.getClusterId() != null) {
                        snapshotsByEventId.put(snap.getClusterId(), snap);
                    }
                }
            } catch (Exception ignored) {}
        }

        // 2. Load real processed articles from first-party PostgreSQL archive (bounded, filter-aware SQL pushdown)
        if (processedArticleRepository != null) {
            try {
                boolean hasExplicitFilter = (countryCode != null && !countryCode.isBlank())
                        || (topic != null && !topic.isBlank() && !"ALL".equalsIgnoreCase(topic.trim()))
                        || (query != null && !query.isBlank());

                List<ProcessedArticleEntity> dbArticles = null;
                if (hasExplicitFilter) {
                    Specification<ProcessedArticleEntity> spec = buildFilteredFeedSpec(cutoff, countryCode, topic, query);
                    Page<ProcessedArticleEntity> filteredPage = processedArticleRepository.findAll(
                            spec,
                            PageRequest.of(0, 300)
                    );
                    if (filteredPage != null) {
                        dbArticles = filteredPage.getContent();
                    }
                }

                // Preserve compatibility when no explicit filter is set or repository is a mock stubbing findRecent*
                if (dbArticles == null) {
                    dbArticles = (cutoff != null)
                            ? processedArticleRepository.findRecentWithPublisherAfter(cutoff, PageRequest.of(0, 300))
                            : processedArticleRepository.findRecentWithPublisher(PageRequest.of(0, 300));
                }

                // Prepare correlation candidates once
                List<EventEntity> correlationCandidates = Collections.emptyList();
                if (correlationService != null) {
                    try {
                        correlationCandidates = correlationService.findCandidateEvents();
                    } catch (Exception ignored) {}
                }

                for (ProcessedArticleEntity pa : dbArticles) {
                    CandidateArticle ca = mapProcessedArticle(pa, activeClusters, snapshotsByEventId, correlationCandidates);
                    if (ca.canonicalUrl() != null) {
                        byUrl.putIfAbsent(ca.canonicalUrl().toLowerCase(Locale.ROOT), ca);
                    } else {
                        byUrl.putIfAbsent(ca.id(), ca);
                    }
                }
            } catch (Exception e) {
                log.warn("Failed reading stored processed articles for first-party discovery: {}", e.getMessage());
            }
        }

        // Strict Phase 13O Invariant: Never silently fall back to external GDELT when first-party database is empty.
        return new ArrayList<>(byUrl.values());
    }

    private Specification<ProcessedArticleEntity> buildFilteredFeedSpec(
            Instant cutoff,
            String countryCode,
            String topic,
            String queryText
    ) {
        return (root, criteriaQuery, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isFalse(root.get("isExactDuplicate")));

            Join<ProcessedArticleEntity, PublisherEntity> publisherJoin = null;
            if (Long.class != criteriaQuery.getResultType() && long.class != criteriaQuery.getResultType()) {
                root.fetch("publisher", JoinType.LEFT);
                root.fetch("source", JoinType.LEFT);
                root.fetch("collectedArticle", JoinType.LEFT);
                criteriaQuery.orderBy(
                        cb.desc(cb.coalesce(root.get("normalizedPublishedAt"), root.get("createdAt")))
                );
            }
            publisherJoin = root.join("publisher", JoinType.LEFT);

            if (cutoff != null) {
                predicates.add(cb.greaterThanOrEqualTo(
                        cb.coalesce(root.get("normalizedPublishedAt"), root.get("createdAt")),
                        cutoff
                ));
            }

            if (countryCode != null && !countryCode.isBlank()) {
                String cleanCode = countryCode.trim().toUpperCase(Locale.ROOT);
                List<Predicate> countryOrs = new ArrayList<>();
                countryOrs.add(cb.equal(cb.upper(root.get("countryCode")), cleanCode));
                countryOrs.add(cb.and(
                        cb.isNull(root.get("countryCode")),
                        cb.equal(cb.upper(publisherJoin.get("countryCode")), cleanCode)
                ));
                countryRegistry.resolve(cleanCode).ifPresent(def -> {
                    countryOrs.add(cb.and(
                            cb.isNull(root.get("countryCode")),
                            cb.equal(cb.lower(cb.coalesce(root.get("country"), "")), def.name().toLowerCase(Locale.ROOT))
                    ));
                    for (String subTok : def.subjectTokens()) {
                        countryOrs.add(cb.and(
                                cb.isNull(root.get("countryCode")),
                                cb.like(cb.lower(root.get("title")), "%" + subTok.toLowerCase(Locale.ROOT) + "%")
                        ));
                    }
                });
                predicates.add(cb.or(countryOrs.toArray(new Predicate[0])));
            }

            String canonicalCat = PersonalizedRelevanceEngine.canonicalizeCategoryToken(topic);
            if (canonicalCat != null) {
                predicates.add(cb.or(
                        cb.equal(cb.upper(cb.coalesce(root.get("primaryCategory"), "")), canonicalCat),
                        cb.isNull(root.get("primaryCategory")),
                        cb.equal(cb.upper(root.get("primaryCategory")), "GENERAL_NEWS")
                ));
            }

            if (queryText != null && !queryText.isBlank()) {
                String qPattern = "%" + queryText.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("title")), qPattern),
                        cb.like(cb.lower(cb.coalesce(root.get("summary"), "")), qPattern),
                        cb.like(cb.lower(cb.coalesce(publisherJoin.get("name"), "")), qPattern),
                        cb.like(cb.lower(cb.coalesce(root.get("country"), "")), qPattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private CandidateArticle mapProcessedArticle(
            ProcessedArticleEntity pa,
            List<ClusterSummaryDto> clusters,
            Map<String, EventCorroborationSnapshotEntity> snapshotsByClusterId,
            List<EventEntity> physicalEvents
    ) {
        PublisherEntity pub = null;
        PublisherSourceEntity src = null;
        CollectedArticleEntity collected = null;
        try {
            pub = pa.getPublisher();
        } catch (Exception ignored) {}
        try {
            src = pa.getSource();
        } catch (Exception ignored) {}
        try {
            collected = pa.getCollectedArticle();
        } catch (Exception ignored) {}

        String domain = (pub != null && pub.getCanonicalDomain() != null) ? pub.getCanonicalDomain() : "news";
        String pubName = (pub != null && pub.getName() != null) ? pub.getName() : domain;
        String sourceName = (src != null && src.getSourceName() != null) ? src.getSourceName() : pubName;
        String providerId = (src != null && src.getSourceType() == AccessMethod.PERMITTED_HTML)
                ? "earthpulse-crawler"
                : "earthpulse-rss";
        Instant collectedAt = (collected != null && collected.getCollectedAt() != null)
                ? collected.getCollectedAt()
                : pa.getCreatedAt();
        String pubAtConf = pa.getPublishedAtConfidence() != null ? pa.getPublishedAtConfidence() : "EXACT";
        Double pubReliability = resolveReliability(pub, domain);

        List<String> secondaryCats = extractSecondaryCategories(pa.getMatchedCategories(), pa.getPrimaryCategory());
        ProcessingCategory primaryCatEnum = ProcessingCategory.fromString(pa.getPrimaryCategory());
        String displayCat = (primaryCatEnum != null) ? primaryCatEnum.getDisplayName() : pa.getPrimaryCategory();

        Instant pubTime = pa.getNormalizedPublishedAt() != null ? pa.getNormalizedPublishedAt() : pa.getCreatedAt();
        String cCode = pa.getCountryCode() != null ? pa.getCountryCode() : (pub != null ? pub.getCountryCode() : null);

        // Attempt lightweight correlation match with physical events
        EventCorrelationDto correlation = null;
        if (correlationService != null && physicalEvents != null && !physicalEvents.isEmpty()) {
            try {
                NewsArticleDto temp = new NewsArticleDto(
                        pa.getId().toString(), pa.getTitle(), pa.getCanonicalUrl(), null,
                        domain, pubTime != null ? pubTime.toString() : null, pubTime,
                        null, pa.getLanguage(), cCode, pa.getPrimaryCategory(),
                        pa.getLatitude(), pa.getLongitude(), pa.getCity()
                );
                List<NewsArticleDto> corrList = correlationService.correlateArticles(List.of(temp), physicalEvents);
                if (!corrList.isEmpty()) {
                    correlation = corrList.get(0).correlatedEvent();
                }
            } catch (Exception ignored) {}
        }

        // Check cluster match if correlatedEvent points to cluster or domain+headline match
        ClusterSummaryDto matchedCluster = findMatchingCluster(pa.getTitle(), correlation, clusters);

        // Syndicated wire copies represent 1 originating wire unit and must never inflate independent corroboration
        int corrCount = 1;
        String corrStrength = "SINGLE_SOURCE";
        String breakingState = "NORMAL";
        boolean isBreaking = false;
        String clusterId = null;
        String clusterTitle = null;
        String clusterEvolution = null;
        Double clusterImpact = null;

        if (matchedCluster != null) {
            clusterId = matchedCluster.clusterId();
            clusterTitle = matchedCluster.title();
            clusterEvolution = matchedCluster.evolutionState() != null ? matchedCluster.evolutionState().name() : null;
            clusterImpact = matchedCluster.impactScore();
            corrCount = Math.max(corrCount, matchedCluster.independentPublisherCount());
            if (matchedCluster.corroborationStrength() != null) {
                corrStrength = matchedCluster.corroborationStrength();
            }
            if (matchedCluster.breakingNewsState() != null) {
                breakingState = matchedCluster.breakingNewsState();
            }
            isBreaking = Boolean.TRUE.equals(matchedCluster.isBreaking());
        } else if (correlation != null && correlation.eventId() != null) {
            EventCorroborationSnapshotEntity snap = snapshotsByClusterId.get("cluster-" + correlation.eventId());
            if (snap == null) snap = snapshotsByClusterId.get(correlation.eventId());
            if (snap != null) {
                clusterId = snap.getClusterId();
                clusterTitle = correlation.eventTitle();
                clusterEvolution = "EMERGING";
                corrCount = Math.max(corrCount, snap.getIndependentPublisherCount());
                corrStrength = snap.getCorroborationStrength();
                breakingState = snap.getBreakingNewsState();
                isBreaking = snap.isBreaking();
            }
        }

        Double lat = PersonalizedRelevanceEngine.isValidCoordinatePair(pa.getLatitude(), pa.getLongitude())
                ? pa.getLatitude() : null;
        Double lon = (lat != null) ? pa.getLongitude() : null;

        return new CandidateArticle(
                pa.getId() != null ? pa.getId().toString() : UUID.randomUUID().toString(),
                pa.getTitle(),
                pa.getSummary(),
                pa.getCanonicalUrl(),
                domain,
                pubName,
                providerId,
                pubTime,
                pubAtConf,
                collectedAt,
                sourceName,
                pa.getLanguage(),
                pa.getPrimaryCategory(),
                displayCat,
                secondaryCats,
                pa.getCountry(),
                cCode,
                pa.getStateProvince(),
                pa.getCity(),
                lat,
                lon,
                pa.getGeographicScope(),
                pa.isSyndicated(),
                pa.getSyndicationClusterId(),
                Math.max(1, pa.getSyndicatedSourceCount()),
                corrCount,
                corrStrength,
                pubReliability,
                breakingState,
                isBreaking,
                clusterId,
                clusterTitle,
                clusterEvolution,
                clusterImpact,
                correlation
        );
    }

    private Double resolveReliability(PublisherEntity pub, String domain) {
        if (reliabilityEngine != null) {
            try {
                if (pub != null) {
                    return reliabilityEngine.evaluatePublisherReliability(pub).reliabilityScore();
                }
                if (domain != null && !domain.isBlank()) {
                    return reliabilityEngine.evaluateDomainReliability(domain).reliabilityScore();
                }
            } catch (Exception ignored) {}
        }
        return (pub != null && pub.getTrustScore() != null) ? pub.getTrustScore() * 100.0 : 60.0;
    }

    private ClusterSummaryDto findMatchingCluster(
            String title,
            EventCorrelationDto correlation,
            List<ClusterSummaryDto> clusters
    ) {
        if (clusters == null || clusters.isEmpty()) return null;
        if (correlation != null && correlation.eventId() != null) {
            for (ClusterSummaryDto cl : clusters) {
                if (cl.clusterId().contains(correlation.eventId())) {
                    return cl;
                }
            }
        }
        if (title != null && !title.isBlank()) {
            String lower = title.toLowerCase(Locale.ROOT);
            for (ClusterSummaryDto cl : clusters) {
                if (cl.title() != null && shareSignificantKeywordOverlap(lower, cl.title().toLowerCase(Locale.ROOT))) {
                    return cl;
                }
            }
        }
        return null;
    }

    private boolean shareSignificantKeywordOverlap(String a, String b) {
        String[] wordsA = a.replaceAll("[^a-z0-9\\s]", " ").split("\\s+");
        Set<String> setB = new HashSet<>(Arrays.asList(b.replaceAll("[^a-z0-9\\s]", " ").split("\\s+")));
        int hits = 0;
        for (String w : wordsA) {
            if (w.length() >= 5 && setB.contains(w)) {
                hits++;
                if (hits >= 3) return true;
            }
        }
        return false;
    }

    private List<String> extractSecondaryCategories(String json, String primaryCategory) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            List<String> cats = new ArrayList<>();
            for (Map<String, Object> entry : parsed) {
                Object catObj = entry.get("category");
                if (catObj != null) {
                    String catStr = catObj.toString();
                    if (!catStr.equalsIgnoreCase(primaryCategory) && !cats.contains(catStr)) {
                        cats.add(catStr);
                    }
                }
            }
            return cats;
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    private Map<String, Object> buildPreferencesSummary(ValidatedPreferences prefs, boolean applied) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("personalizationEnabled", applied);
        map.put("interestCount", prefs.interests().size());
        map.put("categoryCount", prefs.categories().size());
        map.put("countryCount", prefs.countryCodes().size());
        map.put("regionCount", prefs.regions().size());
        map.put("cityCount", prefs.cities().size());
        return map;
    }

    private Instant resolveCutoffInstant(String timeRange) {
        Instant now = Instant.now();
        return switch (timeRange) {
            case "1h" -> now.minus(1, ChronoUnit.HOURS);
            case "24h" -> now.minus(24, ChronoUnit.HOURS);
            case "48h" -> now.minus(48, ChronoUnit.HOURS);
            case "7d" -> now.minus(7, ChronoUnit.DAYS);
            case "30d" -> now.minus(30, ChronoUnit.DAYS);
            default -> null; // "all"
        };
    }

    private String sanitizeTimeRange(String timeRange) {
        if (timeRange == null || timeRange.isBlank()) return "all";
        return switch (timeRange.trim().toLowerCase(Locale.ROOT)) {
            case "1h", "24h", "48h", "7d", "30d", "all" -> timeRange.trim().toLowerCase(Locale.ROOT);
            default -> "all";
        };
    }

    private String sanitizeMode(String mode) {
        if (mode == null || mode.isBlank()) return "top_stories";
        return switch (mode.trim().toLowerCase(Locale.ROOT)) {
            case "top_stories", "latest", "topics", "geographic", "events" -> mode.trim().toLowerCase(Locale.ROOT);
            default -> "top_stories";
        };
    }

    private String mapClusterTimespan(String timeRange) {
        return switch (timeRange) {
            case "24h", "1h" -> "24h";
            case "48h" -> "48h";
            default -> "7d";
        };
    }

    private String mapNewsTimespan(String timeRange) {
        return switch (timeRange) {
            case "24h", "1h" -> "24h";
            case "48h" -> "48h";
            default -> "7d";
        };
    }
}
