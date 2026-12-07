package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.intelligence.dto.*;
import com.earthpulse.api.intelligence.model.CorroborationStrength;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Instant;
import java.util.*;

/**
 * Deterministic corroboration engine for incident clusters.
 *
 * Distinguishes genuine independent reporting from syndicated wire copies,
 * calculates independent publisher count and corroboration strength,
 * and tracks source diversity across countries and regions.
 */
@Component
public class PublisherCorroborationEngine {

    private static final Logger log = LoggerFactory.getLogger(PublisherCorroborationEngine.class);

    private static final Set<String> KNOWN_WIRE_PATTERNS = Set.of(
            "reuters", "apnews", "associated press", "afp", "pti", "press trust of india",
            "ani", "asian news international", "bloomberg", "xinhua", "tass", "upi"
    );

    private final PublisherRepository publisherRepository;
    private final PublisherReliabilityEngine reliabilityEngine;

    public PublisherCorroborationEngine(
            PublisherRepository publisherRepository,
            PublisherReliabilityEngine reliabilityEngine
    ) {
        this.publisherRepository = publisherRepository;
        this.reliabilityEngine = reliabilityEngine;
    }

    /**
     * Evaluates independent publisher corroboration for an incident cluster.
     */
    public EventCorroborationDto evaluateCorroboration(
            String clusterId,
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            List<NewsArticleDto> articles
    ) {
        if (articles == null || articles.isEmpty()) {
            boolean hasTelemetry = canonicalEvent != null || (linkedEvents != null && !linkedEvents.isEmpty());
            CorroborationStrength strength = hasTelemetry ? CorroborationStrength.SINGLE_SOURCE : CorroborationStrength.UNCONFIRMED;
            double score = hasTelemetry ? 25.0 : 0.0;
            String rationale = hasTelemetry
                    ? "Verified by physical sensor telemetry directly; no independent press reports currently attached."
                    : "No corroborating reports or verified physical sensor signals recorded.";

            SourceDiversityDto emptyDiversity = new SourceDiversityDto(
                    0.0, 0, 0, false, List.of(), hasTelemetry ? List.of("SENSOR_TELEMETRY") : List.of(), 0.0
            );

            return new EventCorroborationDto(
                    clusterId,
                    0,
                    0,
                    0,
                    strength,
                    score,
                    0,
                    List.of(),
                    List.of(),
                    List.of(),
                    emptyDiversity,
                    rationale
            );
        }

        // 1. Group articles by canonical root domain / publisher
        Map<String, List<NewsArticleDto>> byDomain = new LinkedHashMap<>();
        for (NewsArticleDto art : articles) {
            String domain = extractDomain(art);
            byDomain.computeIfAbsent(domain, k -> new ArrayList<>()).add(art);
        }

        // 2. Identify syndicated wire clusters (articles sharing wire headline fingerprint or wire mentions)
        Map<String, List<NewsArticleDto>> syndicatedGroups = new HashMap<>();
        List<NewsArticleDto> independentArticles = new ArrayList<>();

        for (NewsArticleDto art : articles) {
            String wireClusterKey = detectWireSyndicationKey(art);
            if (wireClusterKey != null) {
                syndicatedGroups.computeIfAbsent(wireClusterKey, k -> new ArrayList<>()).add(art);
            } else {
                independentArticles.add(art);
            }
        }

        // 3. Count distinct independent reporting units:
        // - Distinct domains publishing original reporting
        // - Plus 1 independent unit per wire syndication cluster (even if published across 20 domains)
        Set<String> independentDomains = new HashSet<>();
        for (NewsArticleDto art : independentArticles) {
            independentDomains.add(extractDomain(art));
        }

        // Add the originating domain from each syndicated wire group
        List<SyndicatedWireGroupDto> wireGroupDtos = new ArrayList<>();
        int syndicatedArticleCount = 0;

        for (Map.Entry<String, List<NewsArticleDto>> entry : syndicatedGroups.entrySet()) {
            List<NewsArticleDto> group = entry.getValue();
            if (group.size() > 1) {
                syndicatedArticleCount += group.size();
                String origin = group.get(0).domain() != null ? group.get(0).domain() : "Wire Service";
                List<String> syndDomains = group.stream().map(this::extractDomain).distinct().toList();
                wireGroupDtos.add(new SyndicatedWireGroupDto(
                        entry.getKey(),
                        origin,
                        group.size(),
                        syndDomains,
                        group.get(0).title()
                ));
                // Wire cluster counts as exactly 1 independent signal
                independentDomains.add(origin.toLowerCase(Locale.ROOT));
            } else {
                // Only 1 copy appeared; treat as single independent article
                independentDomains.add(extractDomain(group.get(0)));
            }
        }

        int independentCount = independentDomains.size();
        CorroborationStrength strength = CorroborationStrength.fromCount(independentCount);

        // 4. Build Publisher Coverage DTOs
        List<PublisherCoverageDto> publisherCoverages = new ArrayList<>();
        Set<String> distinctCountries = new HashSet<>();

        for (Map.Entry<String, List<NewsArticleDto>> entry : byDomain.entrySet()) {
            String domain = entry.getKey();
            List<NewsArticleDto> domainArts = entry.getValue();

            Optional<PublisherEntity> pubOpt = Optional.empty();
            try {
                pubOpt = publisherRepository.findByCanonicalDomain(domain);
            } catch (Exception e) {
                log.debug("Could not lookup publisher for domain {}: {}", domain, e.getMessage());
            }

            String pubName = pubOpt.map(PublisherEntity::getName).orElse(domain);
            String country = pubOpt.map(PublisherEntity::getCountryCode).orElseGet(() -> {
                NewsArticleDto first = domainArts.get(0);
                return first.sourceCountry() != null ? first.sourceCountry() : "INT";
            });
            if (country != null && !country.isBlank()) {
                distinctCountries.add(country.toUpperCase(Locale.ROOT));
            }

            Instant firstReported = null;
            Instant latestReported = null;
            for (NewsArticleDto a : domainArts) {
                Instant pubAt = a.publishedAt() != null ? a.publishedAt() : Instant.now();
                if (firstReported == null || pubAt.isBefore(firstReported)) firstReported = pubAt;
                if (latestReported == null || pubAt.isAfter(latestReported)) latestReported = pubAt;
            }

            Double relScore = pubOpt.map(p -> reliabilityEngine.evaluatePublisherReliability(p).reliabilityScore())
                    .orElse(null);

            publisherCoverages.add(new PublisherCoverageDto(
                    domain,
                    pubName,
                    country,
                    domainArts.size(),
                    pubOpt.isPresent(),
                    relScore,
                    firstReported,
                    latestReported
            ));
        }

        // 5. Source diversity calculation
        List<String> countriesList = new ArrayList<>(distinctCountries);
        Collections.sort(countriesList);
        int countryCount = countriesList.size();
        boolean isMultiNational = countryCount >= 2;

        double diversityScore = calculateDiversityScore(countryCount, byDomain.size());

        List<String> sourceTypes = new ArrayList<>();
        if (canonicalEvent != null) sourceTypes.add("SENSOR_TELEMETRY");
        if (!wireGroupDtos.isEmpty()) sourceTypes.add("WIRE_SERVICE");
        sourceTypes.add("DIGITAL_PRESS");

        SourceDiversityDto diversity = new SourceDiversityDto(
                diversityScore,
                countryCount,
                Math.max(1, countryCount),
                isMultiNational,
                countriesList,
                sourceTypes,
                null
        );

        // Corroboration score calculation [0 - 100]
        double score = calculateCorroborationScore(independentCount, strength, countryCount, canonicalEvent != null);

        String rationale = String.format(
                Locale.ROOT,
                "Corroborated across %d independent publishing organizations (%d total articles%s) across %d countries.",
                independentCount,
                articles.size(),
                syndicatedArticleCount > 0 ? ", including " + syndicatedArticleCount + " syndicated copies" : "",
                countryCount
        );

        return new EventCorroborationDto(
                clusterId,
                independentCount,
                articles.size(),
                syndicatedArticleCount,
                strength,
                score,
                countryCount,
                countriesList,
                publisherCoverages,
                wireGroupDtos,
                diversity,
                rationale
        );
    }

    private String extractDomain(NewsArticleDto art) {
        if (art.domain() != null && !art.domain().isBlank()) {
            return art.domain().trim().toLowerCase(Locale.ROOT);
        }
        if (art.url() != null && !art.url().isBlank()) {
            try {
                URI uri = URI.create(art.url());
                String host = uri.getHost();
                if (host != null) {
                    return host.replaceFirst("^www\\.", "").toLowerCase(Locale.ROOT);
                }
            } catch (Exception ignored) {
            }
        }
        return "unknown";
    }

    private String detectWireSyndicationKey(NewsArticleDto art) {
        String title = art.title() != null ? art.title().toLowerCase(Locale.ROOT) : "";
        String domain = art.domain() != null ? art.domain().toLowerCase(Locale.ROOT) : "";
        for (String wire : KNOWN_WIRE_PATTERNS) {
            if (title.contains("(" + wire + ")")
                    || title.contains(" - " + wire)
                    || title.contains(": " + wire)
                    || title.endsWith(" " + wire)
                    || title.startsWith(wire + ":")
                    || domain.contains(wire)) {
                return "wire-" + wire + "-" + normalizeHeadlineKey(title);
            }
        }
        return null;
    }

    private String normalizeHeadlineKey(String title) {
        String clean = title.replaceAll("[^a-z0-9\\s]", " ").trim();
        String[] words = clean.split("\\s+");
        List<String> significant = new ArrayList<>();
        for (String w : words) {
            if (w.length() > 3) {
                significant.add(w);
                if (significant.size() >= 4) break;
            }
        }
        Collections.sort(significant);
        return String.join("-", significant);
    }

    private double calculateDiversityScore(int countryCount, int publisherCount) {
        double score = 0.0;
        if (countryCount >= 4) score += 0.50;
        else if (countryCount >= 2) score += 0.35;
        else if (countryCount == 1) score += 0.15;

        if (publisherCount >= 5) score += 0.50;
        else if (publisherCount >= 3) score += 0.35;
        else if (publisherCount >= 2) score += 0.20;
        else if (publisherCount == 1) score += 0.10;

        return Math.min(1.0, Math.round(score * 100.0) / 100.0);
    }

    private double calculateCorroborationScore(int independentCount, CorroborationStrength strength, int countryCount, boolean hasTelemetry) {
        double base = strength.getBaseScore();
        if (hasTelemetry) {
            base = Math.min(100.0, base + 15.0);
        }
        if (countryCount >= 2) {
            base = Math.min(100.0, base + 10.0);
        }
        return Math.min(100.0, Math.max(0.0, Math.round(base * 10.0) / 10.0));
    }
}
