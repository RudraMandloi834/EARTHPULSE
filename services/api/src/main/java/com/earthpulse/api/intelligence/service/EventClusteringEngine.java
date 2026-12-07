package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.dto.EventResponse;
import com.earthpulse.api.intelligence.dto.*;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.service.NewsCorrelationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Intelligent incident clustering engine.
 * Unifies disparate physical sensor telemetry and multi-publisher press reports
 * into coherent incident clusters while maintaining strict anti-false-positive guardrails.
 */
@Component
public class EventClusteringEngine {

    private static final Logger log = LoggerFactory.getLogger(EventClusteringEngine.class);

    private static final Set<String> BROAD_TERRITORIES = Set.of(
            "india", "united states", "usa", "us", "china", "russia", "world", "global", "asia", "europe"
    );

    private final NewsCorrelationService correlationService;
    private final EventEvolutionEngine evolutionEngine;
    private final ImpactAssessmentEngine impactEngine;
    private final PublisherCorroborationEngine corroborationEngine;
    private final ConflictingReportEngine conflictEngine;
    private final BreakingNewsEngine breakingNewsEngine;
    private final IntelligenceRankingEngine rankingEngine;

    public EventClusteringEngine(
            NewsCorrelationService correlationService,
            EventEvolutionEngine evolutionEngine,
            ImpactAssessmentEngine impactEngine
    ) {
        this(correlationService, evolutionEngine, impactEngine, null, null, null, null);
    }

    @Autowired
    public EventClusteringEngine(
            NewsCorrelationService correlationService,
            EventEvolutionEngine evolutionEngine,
            ImpactAssessmentEngine impactEngine,
            @Autowired(required = false) PublisherCorroborationEngine corroborationEngine,
            @Autowired(required = false) ConflictingReportEngine conflictEngine,
            @Autowired(required = false) BreakingNewsEngine breakingNewsEngine,
            @Autowired(required = false) IntelligenceRankingEngine rankingEngine
    ) {
        this.correlationService = correlationService;
        this.evolutionEngine = evolutionEngine;
        this.impactEngine = impactEngine;
        this.corroborationEngine = (corroborationEngine != null) ? corroborationEngine : new PublisherCorroborationEngine(null, new PublisherReliabilityEngine(null));
        this.conflictEngine = (conflictEngine != null) ? conflictEngine : new ConflictingReportEngine();
        this.breakingNewsEngine = (breakingNewsEngine != null) ? breakingNewsEngine : new BreakingNewsEngine();
        this.rankingEngine = (rankingEngine != null) ? rankingEngine : new IntelligenceRankingEngine();
    }

    /**
     * Clusters physical events and news articles into unified incident clusters.
     */
    public List<IntelligenceClusterDto> clusterIncidents(
            List<EventEntity> physicalEvents,
            List<NewsArticleDto> newsArticles
    ) {
        List<IntelligenceClusterDto> clusters = new ArrayList<>();
        Set<String> clusteredEventIds = new HashSet<>();
        Set<String> clusteredArticleIds = new HashSet<>();

        List<EventEntity> safeEvents = (physicalEvents != null) ? physicalEvents : Collections.emptyList();
        List<NewsArticleDto> safeArticles = (newsArticles != null) ? newsArticles : Collections.emptyList();

        // Step 1: Form clusters anchored around physical events
        for (EventEntity primaryEvent : safeEvents) {
            if (clusteredEventIds.contains(primaryEvent.getId())) {
                continue;
            }

            List<EventEntity> linkedPhysicalEvents = new ArrayList<>();
            linkedPhysicalEvents.add(primaryEvent);
            clusteredEventIds.add(primaryEvent.getId());

            // Check if other sensor events match the same physical incident (e.g. USGS + GDACS)
            for (EventEntity otherEvent : safeEvents) {
                if (clusteredEventIds.contains(otherEvent.getId())) continue;
                if (isSamePhysicalIncident(primaryEvent, otherEvent)) {
                    linkedPhysicalEvents.add(otherEvent);
                    clusteredEventIds.add(otherEvent.getId());
                }
            }

            // Find matching news articles for this physical incident
            List<NewsArticleDto> matchedArticles = new ArrayList<>();
            for (NewsArticleDto article : safeArticles) {
                if (clusteredArticleIds.contains(article.id())) continue;

                // Evaluate match against any linked physical event
                boolean matches = false;
                for (EventEntity ev : linkedPhysicalEvents) {
                    Optional<EventCorrelationDto> corr = correlationService.evaluateMatch(article, ev);
                    if (corr.isPresent()) {
                        matches = true;
                        break;
                    }
                }

                if (matches) {
                    matchedArticles.add(article);
                    clusteredArticleIds.add(article.id());
                }
            }

            // Deduplicate syndicated wire articles in the cluster
            List<NewsArticleDto> deduplicatedArticles = deduplicateSyndicatedArticles(matchedArticles);

            IntelligenceClusterDto cluster = buildClusterFromPhysicalAnchor(
                    primaryEvent,
                    linkedPhysicalEvents,
                    deduplicatedArticles,
                    matchedArticles
            );
            clusters.add(cluster);
        }

        // Step 2: Cluster remaining unlinked hazard news articles with each other
        List<NewsArticleDto> unlinkedArticles = new ArrayList<>();
        for (NewsArticleDto art : safeArticles) {
            if (!clusteredArticleIds.contains(art.id())) {
                unlinkedArticles.add(art);
            }
        }

        List<List<NewsArticleDto>> newsClusters = clusterUnlinkedNewsArticles(unlinkedArticles);
        for (List<NewsArticleDto> group : newsClusters) {
            for (NewsArticleDto a : group) {
                clusteredArticleIds.add(a.id());
            }
            List<NewsArticleDto> dedupedGroup = deduplicateSyndicatedArticles(group);
            IntelligenceClusterDto cluster = buildClusterFromNewsAnchor(dedupedGroup, group);
            if (cluster != null) {
                clusters.add(cluster);
            }
        }

        // Sort clusters by ranking score descending, then by lastUpdated descending
        clusters.sort((a, b) -> {
            double scoreA = (a.scoreBreakdown() != null) ? a.scoreBreakdown().finalRankScore()
                    : (a.impactAssessment() != null ? a.impactAssessment().score() : 0.0);
            double scoreB = (b.scoreBreakdown() != null) ? b.scoreBreakdown().finalRankScore()
                    : (b.impactAssessment() != null ? b.impactAssessment().score() : 0.0);
            int cmp = Double.compare(scoreB, scoreA);
            if (cmp != 0) return cmp;
            return b.lastUpdated().compareTo(a.lastUpdated());
        });

        return clusters;
    }

    private boolean isSamePhysicalIncident(EventEntity a, EventEntity b) {
        if (a == null || b == null) return false;
        if (a.getCategory() == null || b.getCategory() == null) return false;

        // Categories must align (e.g. both EARTHQUAKE or both FLOOD)
        if (a.getCategory() != b.getCategory()) {
            return false;
        }

        // Temporal window: within 45 minutes of each other
        if (a.getEventTime() != null && b.getEventTime() != null) {
            long diffMins = Math.abs(Duration.between(a.getEventTime(), b.getEventTime()).toMinutes());
            if (diffMins > 45) {
                return false;
            }
        }

        // Spatial proximity: within 100km
        if (isValidCoordinate(a.getLatitude(), a.getLongitude()) && isValidCoordinate(b.getLatitude(), b.getLongitude())) {
            double distKm = calculateHaversineDistanceKm(a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
            return distKm <= 100.0;
        }

        return false;
    }

    private List<List<NewsArticleDto>> clusterUnlinkedNewsArticles(List<NewsArticleDto> articles) {
        List<List<NewsArticleDto>> clusters = new ArrayList<>();
        Set<String> assigned = new HashSet<>();

        for (int i = 0; i < articles.size(); i++) {
            NewsArticleDto seed = articles.get(i);
            if (assigned.contains(seed.id())) continue;

            List<NewsArticleDto> group = new ArrayList<>();
            group.add(seed);
            assigned.add(seed.id());

            Set<String> seedTokens = extractSignificantTokens(seed.title());

            for (int j = i + 1; j < articles.size(); j++) {
                NewsArticleDto candidate = articles.get(j);
                if (assigned.contains(candidate.id())) continue;

                if (shouldGroupArticles(seed, candidate, seedTokens)) {
                    group.add(candidate);
                    assigned.add(candidate.id());
                }
            }

            // Only form a cluster if at least 2 independent reports corroborate
            if (group.size() >= 2) {
                clusters.add(group);
            }
        }
        return clusters;
    }

    private boolean shouldGroupArticles(NewsArticleDto a, NewsArticleDto b, Set<String> aTokens) {
        // 1. Topic / Hazard category must align
        String topicA = a.topic() != null ? a.topic().toUpperCase(Locale.ROOT) : "ALL";
        String topicB = b.topic() != null ? b.topic().toUpperCase(Locale.ROOT) : "ALL";
        if (!topicA.equals(topicB) && !"ALL".equals(topicA) && !"ALL".equals(topicB)) {
            return false;
        }

        // 2. Temporal proximity: within 48 hours
        Instant timeA = a.publishedAt() != null ? a.publishedAt() : Instant.now();
        Instant timeB = b.publishedAt() != null ? b.publishedAt() : Instant.now();
        long diffHours = Math.abs(Duration.between(timeA, timeB).toHours());
        if (diffHours > 48) {
            return false;
        }

        // 3. Coordinate distance if both have verified coordinates
        if (isValidCoordinate(a.latitude(), a.longitude()) && isValidCoordinate(b.latitude(), b.longitude())) {
            double distKm = calculateHaversineDistanceKm(a.latitude(), a.longitude(), b.latitude(), b.longitude());
            if (distKm > 150.0) {
                return false; // Coordinate conflict
            }
            if (distKm <= 75.0) {
                return true;
            }
        }

        // 4. Specific named place token overlap
        Set<String> bTokens = extractSignificantTokens(b.title());
        int sharedCount = 0;
        for (String tok : aTokens) {
            if (bTokens.contains(tok) && !BROAD_TERRITORIES.contains(tok)) {
                sharedCount++;
            }
        }

        return sharedCount >= 2;
    }

    private List<NewsArticleDto> deduplicateSyndicatedArticles(List<NewsArticleDto> articles) {
        if (articles == null || articles.size() <= 1) {
            return articles != null ? articles : Collections.emptyList();
        }

        List<NewsArticleDto> deduplicated = new ArrayList<>();
        Set<String> seenNormalizedUrls = new HashSet<>();
        Set<String> seenTokenFingerprints = new HashSet<>();

        for (NewsArticleDto art : articles) {
            String normUrl = art.url() != null ? art.url().trim().replaceAll("/+$", "").toLowerCase(Locale.ROOT) : "";
            if (!normUrl.isBlank() && seenNormalizedUrls.contains(normUrl)) {
                continue; // duplicate URL
            }
            if (!normUrl.isBlank()) {
                seenNormalizedUrls.add(normUrl);
            }

            // Fingerprint headline tokens (first 5 significant words)
            String fingerprint = generateHeadlineFingerprint(art.title());
            if (!fingerprint.isBlank() && seenTokenFingerprints.contains(fingerprint)) {
                // Secondary syndicated wire copy; domain still counted toward corroboration
                continue;
            }
            if (!fingerprint.isBlank()) {
                seenTokenFingerprints.add(fingerprint);
            }

            deduplicated.add(art);
        }
        return deduplicated;
    }

    private String generateHeadlineFingerprint(String headline) {
        if (headline == null || headline.isBlank()) return "";
        String[] words = headline.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", "").split("\\s+");
        List<String> significant = new ArrayList<>();
        for (String w : words) {
            if (w.length() > 3 && !BROAD_TERRITORIES.contains(w)) {
                significant.add(w);
                if (significant.size() >= 5) break;
            }
        }
        Collections.sort(significant);
        return String.join("-", significant);
    }

    private IntelligenceClusterDto buildClusterFromPhysicalAnchor(
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            List<NewsArticleDto> articles,
            List<NewsArticleDto> allMatchedArticles
    ) {
        String clusterId = "cluster-" + canonicalEvent.getId();
        String title = canonicalEvent.getTitle();
        String summary = canonicalEvent.getSummary();
        String hazardCategory = canonicalEvent.getCategory() != null ? canonicalEvent.getCategory().getKey() : "HAZARD";

        // Collect verified locations
        List<ClusterLocationDto> verifiedLocations = new ArrayList<>();
        if (isValidCoordinate(canonicalEvent.getLatitude(), canonicalEvent.getLongitude())) {
            verifiedLocations.add(new ClusterLocationDto(
                    canonicalEvent.getTitle(),
                    canonicalEvent.getLatitude(),
                    canonicalEvent.getLongitude(),
                    true
            ));
        }

        for (EventEntity ev : linkedEvents) {
            if (ev != canonicalEvent && isValidCoordinate(ev.getLatitude(), ev.getLongitude())) {
                verifiedLocations.add(new ClusterLocationDto(
                        ev.getTitle(),
                        ev.getLatitude(),
                        ev.getLongitude(),
                        false
                ));
            }
        }

        for (NewsArticleDto art : articles) {
            if (isValidCoordinate(art.latitude(), art.longitude())) {
                boolean alreadyPresent = verifiedLocations.stream().anyMatch(l ->
                        Math.abs(l.latitude() - art.latitude()) < 0.01 && Math.abs(l.longitude() - art.longitude()) < 0.01);
                if (!alreadyPresent) {
                    verifiedLocations.add(new ClusterLocationDto(
                            art.locationName() != null ? art.locationName() : art.domain(),
                            art.latitude(),
                            art.longitude(),
                            false
                    ));
                }
            }
        }

        ClusterLocationDto primaryLoc = !verifiedLocations.isEmpty()
                ? verifiedLocations.get(0)
                : new ClusterLocationDto("Regional Context", null, null, true);

        // Compute geographic bounding radius in km
        Double radiusKm = calculateClusterRadius(verifiedLocations);

        // Timestamps
        Instant firstObserved = canonicalEvent.getEventTime() != null ? canonicalEvent.getEventTime() : Instant.now();
        Instant lastUpdated = canonicalEvent.getUpdatedAt() != null ? canonicalEvent.getUpdatedAt() : firstObserved;

        for (NewsArticleDto art : articles) {
            if (art.publishedAt() != null) {
                if (art.publishedAt().isBefore(firstObserved)) firstObserved = art.publishedAt();
                if (art.publishedAt().isAfter(lastUpdated)) lastUpdated = art.publishedAt();
            }
        }

        // Publisher metrics from all matched articles (preserving independent domain corroboration)
        Set<String> distinctDomains = new HashSet<>();
        List<NewsArticleDto> domainSources = (allMatchedArticles != null && !allMatchedArticles.isEmpty()) ? allMatchedArticles : articles;
        for (NewsArticleDto art : domainSources) {
            if (art.domain() != null && !art.domain().isBlank()) {
                distinctDomains.add(art.domain().toLowerCase(Locale.ROOT));
            }
        }

        EventEvolutionEngine.EvolutionResult evolution = evolutionEngine.evaluateEvolution(
                canonicalEvent, linkedEvents, domainSources, firstObserved, lastUpdated
        );

        ImpactAssessmentDto impact = impactEngine.evaluateImpact(
                canonicalEvent, linkedEvents, domainSources, radiusKm, lastUpdated
        );

        // Phase 13L Corroboration, Breaking News, Conflicts, and Ranking
        EventCorroborationDto corroboration = corroborationEngine.evaluateCorroboration(
                clusterId, canonicalEvent, linkedEvents, domainSources
        );

        BreakingNewsStatusDto breakingNews = breakingNewsEngine.evaluateBreakingStatus(
                canonicalEvent, linkedEvents, corroboration, evolution.state(), impact.score(), lastUpdated
        );

        List<ReportConflictDto> conflicts = conflictEngine.detectConflicts(clusterId, domainSources);

        IntelligenceScoreBreakdownDto scoreBreakdown = rankingEngine.evaluateRanking(
                canonicalEvent, linkedEvents, corroboration, breakingNews, hazardCategory,
                evolution.state(), lastUpdated, conflicts.size(), Collections.emptySet(), false
        );

        ClusterEvidenceDto evidence = new ClusterEvidenceDto(
                "Anchored to verified physical hazard telemetry from " + canonicalEvent.getSourceName() + " with multi-publisher cross-referencing.",
                List.of(canonicalEvent.getTitle()),
                hazardCategory,
                radiusKm,
                Math.max(1L, Duration.between(firstObserved, lastUpdated).toHours()),
                corroboration.independentPublisherCount()
        );

        // Build timeline
        List<ClusterTimelineEventDto> timeline = buildTimeline(canonicalEvent, linkedEvents, articles, evolution);

        List<EventResponse> linkedResponses = linkedEvents.stream().map(EventResponse::fromEntity).toList();

        return new IntelligenceClusterDto(
                clusterId,
                title,
                summary,
                hazardCategory,
                evolution.state(),
                evolution.reasoning(),
                impact,
                evidence,
                primaryLoc,
                verifiedLocations,
                firstObserved,
                lastUpdated,
                articles.size(),
                linkedEvents.size(),
                corroboration.independentPublisherCount(),
                linkedResponses,
                articles,
                timeline,
                corroboration,
                breakingNews,
                conflicts,
                scoreBreakdown
        );
    }

    private IntelligenceClusterDto buildClusterFromNewsAnchor(
            List<NewsArticleDto> articles,
            List<NewsArticleDto> allMatchedArticles
    ) {
        if (articles == null || articles.isEmpty()) return null;

        NewsArticleDto primaryArticle = articles.get(0);
        String category = primaryArticle.topic() != null ? primaryArticle.topic().toUpperCase(Locale.ROOT) : "DISASTER";
        String primaryPlace = primaryArticle.locationName() != null ? primaryArticle.locationName() : "Regional";

        String hash = generateHash(category + ":" + primaryArticle.title() + ":" + articles.size());
        String clusterId = "cluster-news-" + hash;
        String title = primaryArticle.title();
        String summary = "Corroborated incident intelligence reported across multiple independent news organizations.";

        List<ClusterLocationDto> verifiedLocations = new ArrayList<>();
        for (NewsArticleDto art : articles) {
            if (isValidCoordinate(art.latitude(), art.longitude())) {
                boolean alreadyPresent = verifiedLocations.stream().anyMatch(l ->
                        Math.abs(l.latitude() - art.latitude()) < 0.01 && Math.abs(l.longitude() - art.longitude()) < 0.01);
                if (!alreadyPresent) {
                    verifiedLocations.add(new ClusterLocationDto(
                            art.locationName() != null ? art.locationName() : art.domain(),
                            art.latitude(),
                            art.longitude(),
                            verifiedLocations.isEmpty()
                    ));
                }
            }
        }

        ClusterLocationDto primaryLoc = !verifiedLocations.isEmpty()
                ? verifiedLocations.get(0)
                : new ClusterLocationDto(primaryPlace, null, null, true);

        Double radiusKm = calculateClusterRadius(verifiedLocations);

        Instant firstObserved = Instant.now();
        Instant lastUpdated = Instant.now();

        for (NewsArticleDto art : articles) {
            if (art.publishedAt() != null) {
                if (art.publishedAt().isBefore(firstObserved)) firstObserved = art.publishedAt();
                if (art.publishedAt().isAfter(lastUpdated)) lastUpdated = art.publishedAt();
            }
        }

        Set<String> distinctDomains = new HashSet<>();
        List<NewsArticleDto> domainSources = (allMatchedArticles != null && !allMatchedArticles.isEmpty()) ? allMatchedArticles : articles;
        for (NewsArticleDto art : domainSources) {
            if (art.domain() != null && !art.domain().isBlank()) {
                distinctDomains.add(art.domain().toLowerCase(Locale.ROOT));
            }
        }

        EventEvolutionEngine.EvolutionResult evolution = evolutionEngine.evaluateEvolution(
                null, Collections.emptyList(), domainSources, firstObserved, lastUpdated
        );

        ImpactAssessmentDto impact = impactEngine.evaluateImpact(
                null, Collections.emptyList(), domainSources, radiusKm, lastUpdated
        );

        // Phase 13L Corroboration, Breaking News, Conflicts, and Ranking
        EventCorroborationDto corroboration = corroborationEngine.evaluateCorroboration(
                clusterId, null, Collections.emptyList(), domainSources
        );

        BreakingNewsStatusDto breakingNews = breakingNewsEngine.evaluateBreakingStatus(
                null, Collections.emptyList(), corroboration, evolution.state(), impact.score(), lastUpdated
        );

        List<ReportConflictDto> conflicts = conflictEngine.detectConflicts(clusterId, domainSources);

        IntelligenceScoreBreakdownDto scoreBreakdown = rankingEngine.evaluateRanking(
                null, Collections.emptyList(), corroboration, breakingNews, category,
                evolution.state(), lastUpdated, conflicts.size(), Collections.emptySet(), false
        );

        ClusterEvidenceDto evidence = new ClusterEvidenceDto(
                "Grouped based on concurrent reporting across " + corroboration.independentPublisherCount() + " independent press sources.",
                extractSignificantTokens(primaryArticle.title()).stream().limit(5).toList(),
                category,
                radiusKm,
                Math.max(1L, Duration.between(firstObserved, lastUpdated).toHours()),
                corroboration.independentPublisherCount()
        );

        List<ClusterTimelineEventDto> timeline = buildTimeline(null, Collections.emptyList(), articles, evolution);

        return new IntelligenceClusterDto(
                clusterId,
                title,
                summary,
                category,
                evolution.state(),
                evolution.reasoning(),
                impact,
                evidence,
                primaryLoc,
                verifiedLocations,
                firstObserved,
                lastUpdated,
                articles.size(),
                0,
                corroboration.independentPublisherCount(),
                Collections.emptyList(),
                articles,
                timeline,
                corroboration,
                breakingNews,
                conflicts,
                scoreBreakdown
        );
    }

    private List<ClusterTimelineEventDto> buildTimeline(
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            List<NewsArticleDto> articles,
            EventEvolutionEngine.EvolutionResult evolution
    ) {
        List<ClusterTimelineEventDto> timeline = new ArrayList<>();

        if (canonicalEvent != null && canonicalEvent.getEventTime() != null) {
            timeline.add(new ClusterTimelineEventDto(
                    "tl-ev-" + canonicalEvent.getId(),
                    canonicalEvent.getEventTime(),
                    canonicalEvent.getTitle(),
                    canonicalEvent.getSummary(),
                    "PHYSICAL_SENSOR",
                    canonicalEvent.getSourceName(),
                    canonicalEvent.getSourceUrl(),
                    canonicalEvent.getLatitude(),
                    canonicalEvent.getLongitude()
            ));
        }

        if (linkedEvents != null) {
            for (EventEntity ev : linkedEvents) {
                if (canonicalEvent != null && ev.getId().equals(canonicalEvent.getId())) continue;
                if (ev.getEventTime() != null) {
                    timeline.add(new ClusterTimelineEventDto(
                            "tl-ev-" + ev.getId(),
                            ev.getEventTime(),
                            ev.getTitle(),
                            ev.getSummary(),
                            "PHYSICAL_SENSOR",
                            ev.getSourceName(),
                            ev.getSourceUrl(),
                            ev.getLatitude(),
                            ev.getLongitude()
                    ));
                }
            }
        }

        if (articles != null) {
            for (NewsArticleDto art : articles) {
                Instant time = art.publishedAt() != null ? art.publishedAt() : Instant.now();
                timeline.add(new ClusterTimelineEventDto(
                        "tl-art-" + art.id(),
                        time,
                        art.title(),
                        "Reported by " + (art.domain() != null ? art.domain() : "News Source"),
                        "NEWS_REPORT",
                        art.domain() != null ? art.domain() : "News Source",
                        art.url(),
                        art.latitude(),
                        art.longitude()
                ));
            }
        }

        // Add current evolution state snapshot
        timeline.add(new ClusterTimelineEventDto(
                "tl-status-current",
                Instant.now(),
                "Evolution Assessment: " + evolution.state().getLabel(),
                evolution.reasoning(),
                "STATUS_CHANGE",
                "EARTHPULSE Intelligence Engine",
                null,
                null,
                null
        ));

        timeline.sort(Comparator.comparing(ClusterTimelineEventDto::timestamp));
        return timeline;
    }

    private Double calculateClusterRadius(List<ClusterLocationDto> locations) {
        if (locations == null || locations.size() <= 1) {
            return 25.0; // Default nominal incident radius
        }

        double maxDist = 0.0;
        for (int i = 0; i < locations.size(); i++) {
            ClusterLocationDto locA = locations.get(i);
            if (locA.latitude() == null || locA.longitude() == null) continue;
            for (int j = i + 1; j < locations.size(); j++) {
                ClusterLocationDto locB = locations.get(j);
                if (locB.latitude() == null || locB.longitude() == null) continue;

                double d = calculateHaversineDistanceKm(locA.latitude(), locA.longitude(), locB.latitude(), locB.longitude());
                if (d > maxDist) maxDist = d;
            }
        }

        return Math.max(25.0, Math.round(maxDist * 10.0) / 10.0);
    }

    private Set<String> extractSignificantTokens(String title) {
        if (title == null || title.isBlank()) return Collections.emptySet();
        String[] words = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", "").split("\\s+");
        Set<String> tokens = new HashSet<>();
        for (String w : words) {
            if (w.length() > 3 && !BROAD_TERRITORIES.contains(w)) {
                tokens.add(w);
            }
        }
        return tokens;
    }

    private String generateHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return UUID.randomUUID().toString().substring(0, 8);
        }
    }

    private boolean isValidCoordinate(Double lat, Double lon) {
        if (lat == null || lon == null) return false;
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return false;
        return Math.abs(lat) > 0.0001 || Math.abs(lon) > 0.0001;
    }

    private double calculateHaversineDistanceKm(double lat1, double lon1, double lat2, double lon2) {
        final int R = 6371;
        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lon2 - lon1);
        double a = Math.sin(latDistance / 2) * Math.sin(latDistance / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2) * Math.sin(lonDistance / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }
}
