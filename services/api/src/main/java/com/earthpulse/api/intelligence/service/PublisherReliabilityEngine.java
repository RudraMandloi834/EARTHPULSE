package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.intelligence.dto.PublisherReliabilityDto;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

/**
 * Transparent, deterministic publisher reliability intelligence engine.
 *
 * Evaluates provenance, registry verification status, historical availability,
 * and metadata completeness. Missing evidence is strictly never treated as negative evidence.
 */
@Component
public class PublisherReliabilityEngine {

    public static final String ALGORITHM_VERSION = "1.0.0";

    private final PublisherRepository publisherRepository;

    public PublisherReliabilityEngine(PublisherRepository publisherRepository) {
        this.publisherRepository = publisherRepository;
    }

    /**
     * Evaluates reliability for an established publisher entity from the registry.
     */
    public PublisherReliabilityDto evaluatePublisherReliability(PublisherEntity publisher) {
        if (publisher == null) {
            return fallbackUnregistered("unknown", "Unknown Publisher");
        }
        return evaluateInternal(
                publisher.getId() != null ? publisher.getId().toString() : null,
                publisher.getName(),
                publisher.getCanonicalDomain(),
                publisher.getEligibilityStatus(),
                publisher.getHealthStatus(),
                safeGetSources(publisher),
                null
        );
    }

    /**
     * Evaluates reliability for an arbitrary domain, looking up registry data if available.
     */
    public PublisherReliabilityDto evaluateDomainReliability(String domain) {
        if (domain == null || domain.isBlank()) {
            return fallbackUnregistered("unknown", "Unknown Publisher");
        }
        String cleanDomain = domain.trim().toLowerCase(Locale.ROOT);
        Optional<PublisherEntity> pubOpt = Optional.empty();
        try {
            pubOpt = publisherRepository.findByCanonicalDomainWithSources(cleanDomain);
        } catch (Exception e) {
            try {
                pubOpt = publisherRepository.findByCanonicalDomain(cleanDomain);
            } catch (Exception ignored) {
            }
        }

        if (pubOpt.isPresent()) {
            return evaluatePublisherReliability(pubOpt.get());
        }
        return fallbackUnregistered(cleanDomain, cleanDomain);
    }

    /**
     * Evaluates reliability including specific article metadata samples.
     */
    public PublisherReliabilityDto evaluateWithArticleMetadata(PublisherEntity publisher, List<NewsArticleDto> sampleArticles) {
        if (publisher == null) {
            String domain = (sampleArticles != null && !sampleArticles.isEmpty() && sampleArticles.get(0).domain() != null)
                    ? sampleArticles.get(0).domain()
                    : "unknown";
            return fallbackUnregistered(domain, domain);
        }
        return evaluateInternal(
                publisher.getId() != null ? publisher.getId().toString() : null,
                publisher.getName(),
                publisher.getCanonicalDomain(),
                publisher.getEligibilityStatus(),
                publisher.getHealthStatus(),
                safeGetSources(publisher),
                sampleArticles
        );
    }

    private List<PublisherSourceEntity> safeGetSources(PublisherEntity publisher) {
        if (publisher == null) {
            return Collections.emptyList();
        }
        try {
            List<PublisherSourceEntity> s = publisher.getSources();
            if (s != null) {
                return new ArrayList<>(s);
            }
        } catch (Exception ignored) {
            // Detached entity or lazy loading outside persistence context
        }
        return Collections.emptyList();
    }

    private PublisherReliabilityDto evaluateInternal(
            String publisherId,
            String name,
            String domain,
            PolicyEligibility eligibility,
            HealthStatus health,
            List<PublisherSourceEntity> sources,
            List<NewsArticleDto> sampleArticles
    ) {
        Map<String, Double> components = new LinkedHashMap<>();
        List<String> signals = new ArrayList<>();
        List<String> missingNotes = new ArrayList<>();

        // 1. Provenance & Verification (0 - 30 pts)
        double provenanceScore = 15.0; // Baseline neutral
        if (eligibility == PolicyEligibility.ALLOWED) {
            provenanceScore = 30.0;
            signals.add("Provenance: Source registry verification status is fully confirmed/ALLOWED (+30 pts)");
        } else if (eligibility == PolicyEligibility.RESTRICTED) {
            provenanceScore = 20.0;
            signals.add("Provenance: Source verified with specific policy constraints (+20 pts)");
        } else if (eligibility == PolicyEligibility.UNCERTAIN) {
            provenanceScore = 18.0;
            signals.add("Provenance: Registered source pending policy confirmation (+18 pts)");
            missingNotes.add("Complete policy eligibility audit is pending.");
        } else if (eligibility == PolicyEligibility.DISABLED) {
            provenanceScore = 5.0;
            signals.add("Provenance: Publisher administratively disabled in registry (+5 pts)");
        } else {
            signals.add("Provenance: Standard baseline evaluation (+15 pts)");
            missingNotes.add("Source registry verification record not established.");
        }
        components.put("provenance", provenanceScore);

        // 2. Technical Source Health & Availability (0 - 25 pts)
        double healthScore = 15.0; // Baseline neutral
        if (health == HealthStatus.HEALTHY) {
            healthScore = 25.0;
            signals.add("Technical Health: Consistently healthy collection telemetry (+25 pts)");
        } else if (health == HealthStatus.DEGRADED) {
            healthScore = 15.0;
            signals.add("Technical Health: Occasional endpoint timeouts or transient errors (+15 pts)");
        } else if (health == HealthStatus.UNAVAILABLE) {
            healthScore = 5.0;
            signals.add("Technical Health: Unreachable or failing health checks (+5 pts)");
        } else {
            signals.add("Technical Health: Unobserved/baseline availability (+15 pts)");
            missingNotes.add("Longitudinal feed health monitoring data not yet accumulated.");
        }
        components.put("sourceHealth", healthScore);

        // 3. Metadata Completeness (0 - 25 pts)
        double metadataScore = 15.0; // Default baseline
        if (sampleArticles != null && !sampleArticles.isEmpty()) {
            double pts = 0.0;
            int withDate = 0;
            int withLocation = 0;
            int withTopic = 0;

            for (NewsArticleDto art : sampleArticles) {
                if (art.publishedAt() != null) withDate++;
                if (art.locationName() != null || (art.latitude() != null && art.longitude() != null)) withLocation++;
                if (art.topic() != null && !"ALL".equalsIgnoreCase(art.topic())) withTopic++;
            }

            int n = sampleArticles.size();
            pts += (withDate >= (n / 2.0)) ? 10.0 : 5.0;
            pts += (withLocation >= (n / 2.0)) ? 8.0 : 4.0;
            pts += (withTopic >= (n / 2.0)) ? 7.0 : 4.0;
            metadataScore = pts;
            signals.add(String.format(Locale.ROOT, "Metadata Completeness: Validated across %d article records (+%.1f pts)", n, metadataScore));
        } else {
            signals.add("Metadata Completeness: Baseline score applied (+15 pts)");
            missingNotes.add("No specific article metadata sample attached to reliability query.");
        }
        components.put("metadataQuality", metadataScore);

        // 4. Reporting Independence (0 - 20 pts)
        double independenceScore = 15.0;
        if (sources != null && !sources.isEmpty()) {
            boolean hasMultipleSources = sources.size() >= 2;
            independenceScore = hasMultipleSources ? 20.0 : 16.0;
            signals.add("Reporting Independence: Established multi-feed publisher presence (+ " + independenceScore + " pts)");
        } else {
            signals.add("Reporting Independence: Baseline non-syndicated reporting (+15 pts)");
        }
        components.put("reportingIndependence", independenceScore);

        double totalScore = provenanceScore + healthScore + metadataScore + independenceScore;
        totalScore = Math.min(100.0, Math.max(0.0, Math.round(totalScore * 10.0) / 10.0));

        ConfidenceLevel confidence = ConfidenceLevel.LOW;
        if ((publisherId != null || eligibility == PolicyEligibility.ALLOWED) && health == HealthStatus.HEALTHY) {
            confidence = ConfidenceLevel.HIGH;
        } else if (publisherId != null || eligibility != null) {
            confidence = ConfidenceLevel.MEDIUM;
        }

        return new PublisherReliabilityDto(
                publisherId,
                name != null ? name : domain,
                domain,
                totalScore,
                confidence,
                ALGORITHM_VERSION,
                components,
                signals,
                missingNotes,
                Instant.now()
        );
    }

    private PublisherReliabilityDto fallbackUnregistered(String domain, String name) {
        Map<String, Double> components = new LinkedHashMap<>();
        components.put("provenance", 15.0);
        components.put("sourceHealth", 15.0);
        components.put("metadataQuality", 15.0);
        components.put("reportingIndependence", 15.0);

        List<String> signals = List.of(
                "Provenance: Neutral baseline score for unregistered/external publisher domain (+15 pts)",
                "Technical Health: No negative health signals detected (+15 pts)",
                "Metadata Completeness: Default baseline (+15 pts)",
                "Reporting Independence: Default baseline (+15 pts)"
        );

        List<String> missingNotes = List.of(
                "Publisher is not yet enrolled in the local registry catalog.",
                "Missing evidence is not treated as negative evidence."
        );

        return new PublisherReliabilityDto(
                null,
                name,
                domain,
                60.0,
                ConfidenceLevel.LOW,
                ALGORITHM_VERSION,
                components,
                signals,
                missingNotes,
                Instant.now()
        );
    }
}
