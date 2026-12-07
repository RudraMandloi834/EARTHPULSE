package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.intelligence.dto.*;
import com.earthpulse.api.intelligence.entity.EventCorroborationSnapshotEntity;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.intelligence.repository.EventCorroborationSnapshotRepository;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.NewsService;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for orchestrating advanced event clustering, lifecycle evolution,
 * publisher corroboration, conflicting report intelligence, and explainable ranking.
 *
 * Integrates live provider feeds, verified physical telemetry, and locally processed
 * articles from RSS and Python Scrapy web crawler into a unified intelligence pipeline.
 */
@Service
public class EventIntelligenceService {

    private static final Logger log = LoggerFactory.getLogger(EventIntelligenceService.class);
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private final EventRepository eventRepository;
    private final NewsService newsService;
    private final EventClusteringEngine clusteringEngine;
    private final ProcessedArticleRepository processedArticleRepository;
    private final PublisherRepository publisherRepository;
    private final EventCorroborationSnapshotRepository snapshotRepository;
    private final PublisherReliabilityEngine reliabilityEngine;
    private final ObjectMapper objectMapper;

    // In-memory cache by timespan
    private record CachedClusterSet(List<IntelligenceClusterDto> clusters, Instant cachedAt) {}
    private final Map<String, CachedClusterSet> cache = new ConcurrentHashMap<>();

    public EventIntelligenceService(
            EventRepository eventRepository,
            NewsService newsService,
            EventClusteringEngine clusteringEngine
    ) {
        this(eventRepository, newsService, clusteringEngine, null, null, null, null, null);
    }

    @Autowired
    public EventIntelligenceService(
            EventRepository eventRepository,
            NewsService newsService,
            EventClusteringEngine clusteringEngine,
            @Autowired(required = false) ProcessedArticleRepository processedArticleRepository,
            @Autowired(required = false) PublisherRepository publisherRepository,
            @Autowired(required = false) EventCorroborationSnapshotRepository snapshotRepository,
            @Autowired(required = false) PublisherReliabilityEngine reliabilityEngine,
            @Autowired(required = false) ObjectMapper objectMapper
    ) {
        this.eventRepository = eventRepository;
        this.newsService = newsService;
        this.clusteringEngine = clusteringEngine;
        this.processedArticleRepository = processedArticleRepository;
        this.publisherRepository = publisherRepository;
        this.snapshotRepository = snapshotRepository;
        this.reliabilityEngine = reliabilityEngine;
        this.objectMapper = (objectMapper != null) ? objectMapper : new ObjectMapper();
    }

    /**
     * Backward-compatible retrieval of paginated cluster summaries.
     */
    public PagedResponse<ClusterSummaryDto> getClusters(
            String status,
            String category,
            String timespan,
            Double minImpact,
            int page,
            int size
    ) {
        return getClusters(status, category, timespan, minImpact, null, null, null, false, page, size);
    }

    /**
     * Retrieves paginated cluster summaries filtered by status, category, timespan, impact,
     * breaking status, and minimum corroboration strength.
     */
    public PagedResponse<ClusterSummaryDto> getClusters(
            String status,
            String category,
            String timespan,
            Double minImpact,
            Boolean isBreaking,
            String minCorroboration,
            String interests,
            boolean personalized,
            int page,
            int size
    ) {
        String safeTimespan = sanitizeTimespan(timespan);
        List<IntelligenceClusterDto> clusters = getOrComputeClusters(safeTimespan);

        // Parse user preferred topic interests if personalized
        Set<String> interestSet = parseInterests(interests);

        // Apply filters
        List<IntelligenceClusterDto> filtered = clusters.stream()
                .filter(c -> matchesStatus(c, status))
                .filter(c -> matchesCategory(c, category))
                .filter(c -> matchesMinImpact(c, minImpact))
                .filter(c -> matchesBreaking(c, isBreaking))
                .filter(c -> matchesMinCorroboration(c, minCorroboration))
                .toList();

        List<ClusterSummaryDto> summaries = filtered.stream()
                .map(IntelligenceClusterDto::toSummary)
                .toList();

        return PagedResponse.of(summaries, Math.max(0, page), Math.max(1, size));
    }

    /**
     * Retrieves full cluster details by unique cluster ID.
     */
    public Optional<IntelligenceClusterDto> getClusterById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }

        // Check active caches first
        for (CachedClusterSet cached : cache.values()) {
            for (IntelligenceClusterDto c : cached.clusters()) {
                if (c.clusterId().equalsIgnoreCase(id)) {
                    return Optional.of(c);
                }
            }
        }

        // If not in active cache, evaluate clusters for standard 7d window
        List<IntelligenceClusterDto> freshClusters = getOrComputeClusters("7d");
        return freshClusters.stream()
                .filter(c -> c.clusterId().equalsIgnoreCase(id))
                .findFirst();
    }

    /**
     * Retrieves corroboration details for an incident cluster.
     */
    public Optional<EventCorroborationDto> getClusterCorroboration(String id) {
        return getClusterById(id).map(IntelligenceClusterDto::corroboration);
    }

    /**
     * Retrieves conflicting report summaries for an incident cluster.
     */
    public List<ReportConflictDto> getClusterConflicts(String id) {
        return getClusterById(id)
                .map(IntelligenceClusterDto::conflicts)
                .orElse(Collections.emptyList());
    }

    /**
     * Retrieves timeline events for a cluster.
     */
    public List<ClusterTimelineEventDto> getClusterTimeline(String id) {
        return getClusterById(id)
                .map(IntelligenceClusterDto::timeline)
                .orElse(Collections.emptyList());
    }

    /**
     * Retrieves breaking news incident clusters sorted by independent reporting velocity.
     */
    public PagedResponse<ClusterSummaryDto> getBreakingNews(
            String timespan,
            Double minVelocity,
            int page,
            int size
    ) {
        String safeTimespan = sanitizeTimespan(timespan);
        List<IntelligenceClusterDto> clusters = getOrComputeClusters(safeTimespan);

        List<IntelligenceClusterDto> breaking = clusters.stream()
                .filter(c -> c.breakingNews() != null && c.breakingNews().isBreaking())
                .filter(c -> minVelocity == null || (c.breakingNews() != null && c.breakingNews().velocityScore() >= minVelocity))
                .sorted((a, b) -> {
                    double vA = a.breakingNews() != null ? a.breakingNews().velocityScore() : 0.0;
                    double vB = b.breakingNews() != null ? b.breakingNews().velocityScore() : 0.0;
                    return Double.compare(vB, vA);
                })
                .toList();

        List<ClusterSummaryDto> summaries = breaking.stream()
                .map(IntelligenceClusterDto::toSummary)
                .toList();

        return PagedResponse.of(summaries, Math.max(0, page), Math.max(1, size));
    }

    /**
     * Evaluates and retrieves transparent reliability intelligence for a publisher domain or UUID.
     */
    @Transactional(readOnly = true)
    public Optional<PublisherReliabilityDto> getPublisherReliability(String domainOrId) {
        if (domainOrId == null || domainOrId.isBlank()) return Optional.empty();
        if (reliabilityEngine != null) {
            try {
                if (domainOrId.contains("-") && domainOrId.length() == 36 && publisherRepository != null) {
                    try {
                        UUID uuid = UUID.fromString(domainOrId);
                        Optional<PublisherEntity> pub = publisherRepository.findByIdWithSources(uuid);
                        if (pub.isEmpty()) {
                            pub = publisherRepository.findById(uuid);
                        }
                        if (pub.isPresent()) {
                            return Optional.of(reliabilityEngine.evaluatePublisherReliability(pub.get()));
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                return Optional.of(reliabilityEngine.evaluateDomainReliability(domainOrId));
            } catch (Exception e) {
                log.warn("Error evaluating publisher reliability for '{}': {}", domainOrId, e.getMessage());
            }
        }
        return Optional.empty();
    }

    /**
     * Returns cached incident clusters if currently warm, without triggering slow upstream network fetches.
     */
    public List<ClusterSummaryDto> getCachedClustersIfAvailable() {
        Instant now = Instant.now();
        for (CachedClusterSet cached : cache.values()) {
            if (cached != null && Duration.between(cached.cachedAt(), now).compareTo(CACHE_TTL) < 0) {
                return cached.clusters().stream().map(IntelligenceClusterDto::toSummary).toList();
            }
        }
        return Collections.emptyList();
    }

    @org.springframework.context.event.EventListener
    public void onArticlesProcessed(com.earthpulse.api.processing.model.ArticlesProcessedEvent event) {
        if (event != null && event.processedCount() > 0) {
            invalidateCache();
        }
    }

    /**
     * Evicts cluster cache.
     */
    public void invalidateCache() {
        cache.clear();
        log.info("Event intelligence cluster cache cleared.");
    }

    private synchronized List<IntelligenceClusterDto> getOrComputeClusters(String timespan) {
        Instant now = Instant.now();
        CachedClusterSet existing = cache.get(timespan);
        if (existing != null && Duration.between(existing.cachedAt(), now).compareTo(CACHE_TTL) < 0) {
            return existing.clusters();
        }

        log.info("Computing fresh incident intelligence clusters for timespan: {}", timespan);
        List<EventEntity> physicalEvents;
        try {
            // Retrieve recent 150 events sorted chronologically descending
            physicalEvents = eventRepository.findAll(
                    PageRequest.of(0, 150, Sort.by(Sort.Direction.DESC, "eventTime"))
            ).getContent();
        } catch (Exception e) {
            log.error("Failed to query physical events for intelligence clustering: {}", e.getMessage());
            physicalEvents = Collections.emptyList();
        }

        List<NewsArticleDto> newsArticles = new ArrayList<>();
        // 1. Query live news from provider (GDELT / Secondary)
        try {
            NewsResponse newsResponse = newsService.getNews(
                    null,
                    "global",
                    "ALL",
                    null,
                    timespan,
                    "ranked",
                    100
            );
            if (newsResponse != null && newsResponse.articles() != null) {
                newsArticles.addAll(newsResponse.articles());
            }
        } catch (Exception e) {
            log.error("Failed to query news articles for intelligence clustering: {}", e.getMessage());
        }

        // 2. Query locally processed articles from database (RSS and Python Scrapy Web Crawler)
        if (processedArticleRepository != null) {
            try {
                Page<ProcessedArticleEntity> dbArticles = processedArticleRepository.findAllByOrderByNormalizedPublishedAtDesc(
                        PageRequest.of(0, 100)
                );
                Set<String> seenUrls = new HashSet<>();
                for (NewsArticleDto a : newsArticles) {
                    if (a.url() != null) seenUrls.add(a.url().toLowerCase(Locale.ROOT));
                }

                for (ProcessedArticleEntity pa : dbArticles.getContent()) {
                    String canUrl = pa.getCanonicalUrl();
                    if (canUrl != null && seenUrls.contains(canUrl.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    if (canUrl != null) seenUrls.add(canUrl.toLowerCase(Locale.ROOT));

                    PublisherEntity pub = (publisherRepository != null && pa.getPublisherId() != null)
                            ? publisherRepository.findById(pa.getPublisherId()).orElse(null)
                            : null;
                    String domain = pub != null ? pub.getCanonicalDomain() : "news";
                    String country = pa.getCountryCode() != null ? pa.getCountryCode() : (pub != null ? pub.getCountryCode() : "INT");

                    NewsArticleDto dto = new NewsArticleDto(
                            pa.getId().toString(),
                            pa.getTitle(),
                            pa.getCanonicalUrl(),
                            null,
                            domain,
                            pa.getNormalizedPublishedAt() != null ? pa.getNormalizedPublishedAt().toString() : pa.getCreatedAt().toString(),
                            pa.getNormalizedPublishedAt() != null ? pa.getNormalizedPublishedAt() : pa.getCreatedAt(),
                            null,
                            pa.getLanguage(),
                            country,
                            pa.getPrimaryCategory(),
                            pa.getLatitude(),
                            pa.getLongitude(),
                            pa.getCity() != null ? pa.getCity() : pa.getCountry(),
                            null,
                            "HIGH",
                            "Locally ingested via EarthPulse collection engine / web crawler",
                            null,
                            null,
                            "crawler"
                    );
                    newsArticles.add(dto);
                }
            } catch (Exception e) {
                log.warn("Could not query processed articles from database: {}", e.getMessage());
            }
        }

        List<IntelligenceClusterDto> computed = clusteringEngine.clusterIncidents(physicalEvents, newsArticles);

        // Persist snapshots
        persistSnapshots(computed);

        cache.put(timespan, new CachedClusterSet(computed, now));
        return computed;
    }

    private void persistSnapshots(List<IntelligenceClusterDto> clusters) {
        if (snapshotRepository == null || clusters == null) return;
        for (IntelligenceClusterDto cluster : clusters) {
            try {
                EventCorroborationDto corr = cluster.corroboration();
                BreakingNewsStatusDto brk = cluster.breakingNews();
                List<ReportConflictDto> conf = cluster.conflicts();
                IntelligenceScoreBreakdownDto score = cluster.scoreBreakdown();

                EventCorroborationSnapshotEntity entity = snapshotRepository.findByClusterId(cluster.clusterId())
                        .orElseGet(EventCorroborationSnapshotEntity::new);

                entity.setClusterId(cluster.clusterId());
                entity.setIndependentPublisherCount(corr != null ? corr.independentPublisherCount() : cluster.independentPublisherCount());
                entity.setTotalArticleCount(cluster.articleCount());
                entity.setSyndicatedArticleCount(corr != null ? corr.syndicatedArticleCount() : 0);
                entity.setCorroborationStrength(corr != null && corr.corroborationStrength() != null ? corr.corroborationStrength().name() : "UNCONFIRMED");
                entity.setCorroborationScore(corr != null ? corr.corroborationScore() : 0.0);
                entity.setDistinctCountriesCount(corr != null ? corr.distinctCountriesCount() : 0);
                entity.setBreakingNewsState(brk != null && brk.state() != null ? brk.state().name() : "NORMAL");
                entity.setBreaking(brk != null && brk.isBreaking());
                entity.setBreakingVelocity(brk != null ? brk.velocityScore() : 0.0);
                entity.setConflictCount(conf != null ? conf.size() : 0);
                entity.setAlgorithmVersion(score != null ? score.scoringVersion() : "1.0.0");
                entity.setCalculatedAt(Instant.now());

                if (objectMapper != null) {
                    if (corr != null && corr.reportingCountries() != null) {
                        entity.setReportingCountries(objectMapper.writeValueAsString(corr.reportingCountries()));
                    }
                    if (corr != null && corr.sourceDiversity() != null) {
                        entity.setSourceDiversity(objectMapper.writeValueAsString(corr.sourceDiversity()));
                    }
                    if (conf != null) {
                        entity.setConflictsSummary(objectMapper.writeValueAsString(conf));
                    }
                    if (score != null) {
                        entity.setScoreBreakdown(objectMapper.writeValueAsString(score));
                    }
                }

                snapshotRepository.save(entity);
            } catch (Exception e) {
                log.debug("Could not persist cluster snapshot for {}: {}", cluster.clusterId(), e.getMessage());
            }
        }
    }

    private boolean matchesStatus(IntelligenceClusterDto cluster, String status) {
        if (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)) {
            return true;
        }
        EvolutionState state = cluster.evolutionState();
        return state != null && state.name().equalsIgnoreCase(status.trim());
    }

    private boolean matchesCategory(IntelligenceClusterDto cluster, String category) {
        if (category == null || category.isBlank() || "ALL".equalsIgnoreCase(category)) {
            return true;
        }
        String cat = cluster.hazardCategory();
        return cat != null && cat.equalsIgnoreCase(category.trim());
    }

    private boolean matchesMinImpact(IntelligenceClusterDto cluster, Double minImpact) {
        if (minImpact == null || minImpact <= 0.0) {
            return true;
        }
        return cluster.impactAssessment() != null && cluster.impactAssessment().score() >= minImpact;
    }

    private boolean matchesBreaking(IntelligenceClusterDto cluster, Boolean isBreaking) {
        if (isBreaking == null) return true;
        boolean brk = cluster.breakingNews() != null && cluster.breakingNews().isBreaking();
        return isBreaking.equals(brk);
    }

    private boolean matchesMinCorroboration(IntelligenceClusterDto cluster, String minCorroboration) {
        if (minCorroboration == null || minCorroboration.isBlank() || "ALL".equalsIgnoreCase(minCorroboration)) {
            return true;
        }
        int count = cluster.independentPublisherCount();
        return switch (minCorroboration.trim().toUpperCase(Locale.ROOT)) {
            case "HIGHLY_CORROBORATED" -> count >= 8;
            case "STRONG" -> count >= 5;
            case "MODERATE" -> count >= 3;
            case "DEVELOPING" -> count >= 2;
            case "SINGLE_SOURCE" -> count >= 1;
            default -> true;
        };
    }

    private Set<String> parseInterests(String interests) {
        if (interests == null || interests.isBlank()) return Collections.emptySet();
        Set<String> set = new HashSet<>();
        for (String s : interests.split("[,;]")) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty()) set.add(trimmed);
        }
        return set;
    }

    private String sanitizeTimespan(String timespan) {
        if (timespan == null) return "48h";
        String ts = timespan.trim().toLowerCase(Locale.ROOT);
        return switch (ts) {
            case "24h", "48h", "7d" -> ts;
            default -> "48h";
        };
    }
}
