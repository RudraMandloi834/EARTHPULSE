package com.earthpulse.api.sports.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketStatusAuthority;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.service.CricketMatchReadService;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.discovery.service.PersonalizedDiscoveryService;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.sports.dto.SportsNewsCard;
import com.earthpulse.api.sports.dto.SportsSpotlightFeedResponse;
import com.earthpulse.api.sports.dto.SportsSpotlightItem;
import com.earthpulse.api.sports.model.SportsClassification;
import com.earthpulse.api.sports.model.SportsTopic;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unified Sports Spotlight feed: ranked live matches, fixtures, verified
 * results, breaking sports news and trending sports stories in one payload.
 *
 * <p>Data sources (nothing new is crawled):</p>
 * <ul>
 *   <li>Sports news — the existing first-party crawler database via the
 *       existing {@link PersonalizedDiscoveryService} SPORTS discovery (which
 *       performs corroboration, breaking detection, wire deduplication and
 *       transparent scoring), refined by {@link SportsArticleClassifier}.</li>
 *   <li>Matches — the existing cricket provider read services (live, scheduled,
 *       completed). No provider call is triggered by a feed read beyond what
 *       those DB-first read services already do on their own cadence.</li>
 * </ul>
 *
 * <p>The assembled feed is cached in-process for {@link #FEED_CACHE_TTL} so a
 * carousel session performs at most one feed build per window regardless of how
 * many times it rotates.</p>
 */
@Service
public class SportsSpotlightFeedService {

    private static final Logger log = LoggerFactory.getLogger(SportsSpotlightFeedService.class);

    /** The feed is reference data; a short TTL keeps rotation cheap and fresh. */
    static final Duration FEED_CACHE_TTL = Duration.ofSeconds(30);

    /** Bounded SPORTS discovery window (ranked, deduplicated). */
    static final int NEWS_CANDIDATE_LIMIT = 60;

    /** Per-type news caps handed to the ranker. */
    static final int MAX_BREAKING_CARDS = 4;
    static final int MAX_TRENDING_CARDS = 6;

    /** An article older than this can no longer be presented as breaking. */
    static final Duration BREAKING_FRESHNESS_WINDOW = Duration.ofHours(12);

    static final int DEFAULT_LIMIT = 12;
    static final int MAX_LIMIT = 20;

    static final int MATCH_LIVE_LIMIT = 4;
    static final int MATCH_UPCOMING_LIMIT = 4;
    static final int MATCH_RESULT_LIMIT = 4;

    public static final String CACHE_FRESH = "FRESH";
    public static final String CACHE_CACHED = "CACHED";
    public static final String CACHE_STALE = "STALE";

    private final PersonalizedDiscoveryService discoveryService;
    private final ProcessedArticleRepository processedArticleRepository;
    private final CricketMatchReadService matchReadService;
    private final SportsArticleClassifier classifier;
    private final SportsSpotlightRanker ranker;
    private final ObjectMapper objectMapper;
    private final Duration cacheTtl;

    private record CachedFeed(SportsSpotlightFeedResponse response, Instant builtAt) {}
    private final AtomicReference<CachedFeed> cacheRef = new AtomicReference<>();

    @Autowired
    public SportsSpotlightFeedService(
            @Autowired(required = false) PersonalizedDiscoveryService discoveryService,
            @Autowired(required = false) ProcessedArticleRepository processedArticleRepository,
            @Autowired(required = false) CricketMatchReadService matchReadService,
            SportsArticleClassifier classifier,
            SportsSpotlightRanker ranker,
            ObjectMapper objectMapper) {
        this(discoveryService, processedArticleRepository, matchReadService, classifier, ranker,
                objectMapper, FEED_CACHE_TTL);
    }

    /** Test seam: allows a deterministic cache TTL. */
    SportsSpotlightFeedService(
            PersonalizedDiscoveryService discoveryService,
            ProcessedArticleRepository processedArticleRepository,
            CricketMatchReadService matchReadService,
            SportsArticleClassifier classifier,
            SportsSpotlightRanker ranker,
            ObjectMapper objectMapper,
            Duration cacheTtl) {
        this.discoveryService = discoveryService;
        this.processedArticleRepository = processedArticleRepository;
        this.matchReadService = matchReadService;
        this.classifier = classifier;
        this.ranker = ranker;
        this.objectMapper = objectMapper;
        this.cacheTtl = cacheTtl == null ? FEED_CACHE_TTL : cacheTtl;
    }

    /**
     * Returns the ranked spotlight feed. {@code limit} bounds the number of
     * cards (1–{@value #MAX_LIMIT}); the default is {@value #DEFAULT_LIMIT}.
     */
    public SportsSpotlightFeedResponse getSpotlightFeed(Integer limit) {
        int safeLimit = clampLimit(limit);
        Instant now = Instant.now();

        CachedFeed cached = cacheRef.get();
        if (cached != null && Duration.between(cached.builtAt(), now).compareTo(cacheTtl) < 0) {
            return withCacheState(cached.response(), CACHE_CACHED, safeLimit);
        }

        SportsSpotlightFeedResponse built;
        try {
            built = buildFeed(safeLimit, now);
        } catch (Exception e) {
            log.warn("Sports spotlight feed build failed: {}", e.getMessage());
            CachedFeed previous = cacheRef.get();
            if (previous != null) {
                return withCacheState(previous.response(), CACHE_STALE, safeLimit);
            }
            built = emptyResponse(now);
        }
        cacheRef.set(new CachedFeed(built, now));
        return withCacheState(built, CACHE_FRESH, safeLimit);
    }

    public void invalidateCache() {
        cacheRef.set(null);
    }

    // ------------------------------------------------------------------
    // Feed assembly
    // ------------------------------------------------------------------

    private SportsSpotlightFeedResponse buildFeed(int limit, Instant now) {
        NewsSelection news = selectNews(now);
        MatchSelection matches = selectMatches(now);

        List<SportsSpotlightItem> items = ranker.rank(new SportsSpotlightRanker.RankInput(
                news.breaking(), news.trending(),
                matches.live(), matches.upcoming(), matches.results(),
                matches.liveStale(),
                now,
                limit));

        SportsSpotlightFeedResponse.SportsSpotlightMeta meta =
                new SportsSpotlightFeedResponse.SportsSpotlightMeta(
                        news.verifiedAvailable(),
                        news.breaking().size() + news.trending().size(),
                        countType(items, SportsSpotlightItem.TYPE_BREAKING_NEWS)
                                + countType(items, SportsSpotlightItem.TYPE_TRENDING_STORY),
                        countType(items, SportsSpotlightItem.TYPE_LIVE_MATCH)
                                + countType(items, SportsSpotlightItem.TYPE_UPCOMING_MATCH)
                                + countType(items, SportsSpotlightItem.TYPE_MATCH_RESULT),
                        NEWS_CANDIDATE_LIMIT,
                        matches.available(),
                        "News from Earthpulse's first-party, policy-verified crawler sources. "
                                + "Ranking uses verified corroboration, impact and freshness evidence; "
                                + "no engagement metric is measured.");

        return new SportsSpotlightFeedResponse("OK", now, CACHE_FRESH, items, meta);
    }

    private record NewsSelection(
            List<SportsNewsCard> breaking,
            List<SportsNewsCard> trending,
            int verifiedAvailable,
            boolean available) {
    }

    /**
     * Runs the existing SPORTS discovery (DB-only, ranked, deduplicated),
     * refines it with the sport classifier and resolves feed images from the
     * publisher-supplied feed enclosures.
     */
    private NewsSelection selectNews(Instant now) {
        if (discoveryService == null) {
            return new NewsSelection(List.of(), List.of(), 0, false);
        }
        PersonalizedDiscoveryRequest request = new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                null, null, null,
                "SPORTS",
                null,
                "48h",
                null, null, null,
                "ranked", "top_stories",
                false,
                true,
                null, null,
                0, NEWS_CANDIDATE_LIMIT);

        List<PersonalizedArticleDto> ranked;
        try {
            PersonalizedFeedResponse feed = discoveryService.discoverFeed(request);
            ranked = feed == null || feed.items() == null ? List.of() : feed.items();
        } catch (Exception e) {
            log.warn("SPORTS discovery feed unavailable for spotlight: {}", e.getMessage());
            return new NewsSelection(List.of(), List.of(), 0, false);
        }

        List<SportsNewsCard> breaking = new ArrayList<>();
        List<SportsNewsCard> trending = new ArrayList<>();
        for (PersonalizedArticleDto article : ranked) {
            if (article == null || article.title() == null || article.canonicalUrl() == null) {
                continue;
            }
            if (!isHttpUrl(article.canonicalUrl())) {
                continue;
            }
            SportsClassification classification = classifier.classify(
                    article.title(),
                    article.summary(),
                    article.primaryCategory(),
                    article.matchedCategories(),
                    article.canonicalUrl()).orElse(null);
            if (classification == null) {
                continue;
            }
            boolean isBreaking = (article.isBreaking()
                    || "MAJOR_DEVELOPING".equalsIgnoreCase(article.breakingNewsState())
                    || "BREAKING".equalsIgnoreCase(article.breakingNewsState()))
                    && classification.breakingEligible()
                    && isBreakingFresh(article, now);
            SportsNewsCard card = toNewsCard(article, classification);
            if (isBreaking && breaking.size() < MAX_BREAKING_CARDS) {
                breaking.add(card);
            } else if (trending.size() < MAX_TRENDING_CARDS) {
                // Breaking articles beyond MAX_BREAKING_CARDS are demoted to
                // trending rather than dropped, preserving news coverage.
                trending.add(card);
            }
        }
        attachImages(breaking, trending);
        return new NewsSelection(List.copyOf(breaking), List.copyOf(trending),
                ranked.size(), true);
    }

    /**
     * An article is only presented as breaking when its publication time is
     * trustworthy and recent. A story whose timestamp fell back to the
     * collection time, or that is no longer fresh, is demoted to a trending
     * story instead of being advertised as breaking news.
     */
    private boolean isBreakingFresh(PersonalizedArticleDto article, Instant now) {
        String confidence = article.publishedAtConfidence();
        if (confidence == null) {
            return false;
        }
        String normalized = confidence.trim().toUpperCase(Locale.ROOT);
        if (!"EXACT".equals(normalized) && !"ESTIMATED".equals(normalized)) {
            return false;
        }
        Instant publishedAt = article.publishedAt();
        if (publishedAt == null) {
            return false;
        }
        Duration age = Duration.between(publishedAt, now);
        if (age.isNegative()) {
            // A publication time in the future is not breaking evidence.
            return false;
        }
        return age.compareTo(BREAKING_FRESHNESS_WINDOW) < 0;
    }

    private SportsNewsCard toNewsCard(PersonalizedArticleDto article, SportsClassification classification) {
        SportsTopic topic = classification.topic();
        return new SportsNewsCard(
                article.id(),
                article.title(),
                article.summary(),
                article.canonicalUrl(),
                null, // resolved by attachImages
                article.sourceName() != null && !article.sourceName().isBlank()
                        ? article.sourceName()
                        : article.publisherName(),
                article.publisherDomain(),
                article.publishedAt(),
                article.collectedAt(),
                article.publishedAtConfidence(),
                topic == null ? null : topic.name(),
                topic == null ? null : topic.getLabel(),
                article.isBreaking(),
                article.breakingNewsState(),
                article.corroborationCount(),
                article.corroborationStrength(),
                article.publisherReliabilityScore(),
                article.eventImpactScore(),
                article.clusterId(),
                article.relatedPublisherDomains(),
                article.factualScore());
    }

    /**
     * Resolves publisher-distributed feed images (RSS {@code enclosure} /
     * {@code media:content} URLs stored by the existing collector) for the
     * selected cards only. Missing or unsafe URLs stay {@code null}.
     */
    private void attachImages(List<SportsNewsCard> breaking, List<SportsNewsCard> trending) {
        if (processedArticleRepository == null) {
            return;
        }
        List<SportsNewsCard> all = new ArrayList<>(breaking);
        all.addAll(trending);
        List<UUID> ids = new ArrayList<>();
        for (SportsNewsCard card : all) {
            UUID parsed = parseUuid(card.id());
            if (parsed != null) {
                ids.add(parsed);
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        Map<String, String> imagesByArticleId = new HashMap<>();
        try {
            for (ProcessedArticleEntity entity : processedArticleRepository.findWithCollectedByIdIn(ids)) {
                String image = extractFeedImage(entity);
                if (image != null) {
                    imagesByArticleId.put(entity.getId().toString(), image);
                }
            }
        } catch (Exception e) {
            log.debug("Sports spotlight image lookup skipped: {}", e.getMessage());
            return;
        }
        if (imagesByArticleId.isEmpty()) {
            return;
        }
        attach(breaking, imagesByArticleId);
        attach(trending, imagesByArticleId);
    }

    private void attach(List<SportsNewsCard> cards, Map<String, String> imagesByArticleId) {
        for (int i = 0; i < cards.size(); i++) {
            SportsNewsCard card = cards.get(i);
            String image = imagesByArticleId.get(card.id());
            if (image == null) {
                continue;
            }
            cards.set(i, new SportsNewsCard(
                    card.id(), card.title(), card.summary(), card.url(), image,
                    card.sourceName(), card.publisherDomain(), card.publishedAt(), card.collectedAt(),
                    card.publishedAtConfidence(), card.sportTopic(), card.sportTopicLabel(),
                    card.isBreaking(), card.breakingNewsState(), card.corroborationCount(),
                    card.corroborationStrength(), card.publisherReliabilityScore(),
                    card.eventImpactScore(), card.clusterId(), card.relatedPublisherDomains(),
                    card.factualScore()));
        }
    }

    /** Publisher-supplied enclosure/media URL from the collector's raw metadata. */
    private String extractFeedImage(ProcessedArticleEntity entity) {
        CollectedArticleEntity collected = entity.getCollectedArticle();
        if (collected == null || collected.getRawMetadata() == null
                || collected.getRawMetadata().isBlank()) {
            return null;
        }
        try {
            JsonNode metadata = objectMapper.readTree(collected.getRawMetadata());
            JsonNode enclosure = metadata.path("enclosureUrl");
            if (enclosure.isTextual()) {
                String url = enclosure.asText("").trim();
                return isHttpUrl(url) ? url : null;
            }
        } catch (Exception ignored) {
            // Malformed metadata simply means no image.
        }
        return null;
    }

    private record MatchSelection(
            List<CricketMatch> live,
            List<CricketMatch> upcoming,
            List<CricketMatch> results,
            boolean liveStale,
            boolean available) {
    }

    /** Match data comes from the existing DB-first cricket read services. */
    private MatchSelection selectMatches(Instant now) {
        if (matchReadService == null) {
            return new MatchSelection(List.of(), List.of(), List.of(), false, false);
        }
        try {
            CricketResponse<List<CricketMatch>> live = matchReadService.getLive(MATCH_LIVE_LIMIT);
            CricketResponse<List<CricketMatch>> upcoming =
                    matchReadService.getMatches(CricketMatchStatus.SCHEDULED, MATCH_UPCOMING_LIMIT);
            CricketResponse<List<CricketMatch>> results =
                    matchReadService.getMatches(CricketMatchStatus.COMPLETED, MATCH_RESULT_LIMIT);
            boolean stale = live.dataStatus() != null && live.dataStatus().stale();
            // Defense in depth: even if a read service instance does not apply
            // the status-authority verification, the spotlight never emits an
            // active status without a recent authoritative provider observation.
            List<CricketMatch> confirmedLive = new ArrayList<>();
            for (CricketMatch match : safeList(live.data())) {
                CricketMatch verified = CricketStatusAuthority.verify(match, now);
                if (verified != null
                        && verified.status() != null
                        && verified.status().isActivePlay()
                        && verified.statusVerification() == CricketStatusVerification.CONFIRMED) {
                    confirmedLive.add(verified);
                }
            }
            return new MatchSelection(
                    List.copyOf(confirmedLive),
                    safeList(upcoming.data()),
                    safeList(results.data()),
                    stale,
                    true);
        } catch (Exception e) {
            log.warn("Cricket match read unavailable for sports spotlight: {}", e.getMessage());
            return new MatchSelection(List.of(), List.of(), List.of(), false, false);
        }
    }

    // ------------------------------------------------------------------
    // Utilities
    // ------------------------------------------------------------------

    private SportsSpotlightFeedResponse withCacheState(SportsSpotlightFeedResponse response,
                                                       String cacheState, int limit) {
        List<SportsSpotlightItem> items = response.items() == null
                ? List.of()
                : response.items().size() > limit
                ? response.items().subList(0, limit)
                : response.items();
        return new SportsSpotlightFeedResponse(response.status(), response.generatedAt(),
                cacheState, List.copyOf(items), response.meta());
    }

    private SportsSpotlightFeedResponse emptyResponse(Instant now) {
        return new SportsSpotlightFeedResponse("OK", now, CACHE_FRESH, List.of(),
                new SportsSpotlightFeedResponse.SportsSpotlightMeta(0, 0, 0, 0, NEWS_CANDIDATE_LIMIT,
                        false, "Sports spotlight is temporarily unavailable."));
    }

    private int countType(List<SportsSpotlightItem> items, String type) {
        int count = 0;
        for (SportsSpotlightItem item : items) {
            if (type.equals(item.type())) {
                count++;
            }
        }
        return count;
    }

    private static List<CricketMatch> safeList(List<CricketMatch> value) {
        return value == null ? List.of() : value;
    }

    private static int clampLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        return Math.max(1, Math.min(MAX_LIMIT, limit));
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isHttpUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim().toLowerCase(Locale.ROOT);
        return trimmed.startsWith("http://") || trimmed.startsWith("https://");
    }
}
