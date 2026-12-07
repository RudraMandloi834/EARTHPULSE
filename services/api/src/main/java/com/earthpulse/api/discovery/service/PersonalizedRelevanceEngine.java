package com.earthpulse.api.discovery.service;

import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.RelevanceReasonDto;
import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator.ValidatedPreferences;
import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.GeographicRelevanceEngine;
import com.earthpulse.api.news.service.NewsTopicCategory;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Deterministic, explainable personalized discovery relevance & deduplication engine (Phase 13N).
 *
 * Enforces strict EARTHPULSE integrity invariants:
 * - Never alters factual corroboration counts, publisher reliability, breaking state, or event impact.
 * - Strictly separates factualScore from personalizationBoost.
 * - Preserves chronological order in Latest News mode (personalizationBoost = 0.0).
 * - Preserves locality hierarchy (LOCAL > REGIONAL > NATIONAL > UNCERTAIN) when querying a target city.
 * - Deduplicates syndicated wire copies & cluster duplicates without fabricating URLs or attribution.
 */
@Component
public class PersonalizedRelevanceEngine {

    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "from", "that", "this", "after", "says", "near", "over",
            "into", "about", "will", "have", "more", "been", "amid", "could", "would", "their",
            "said", "reports", "report", "news", "latest", "today", "update"
    );

    private static final Set<String> CORROBORATION_TIERS = Set.of(
            "UNCONFIRMED", "SINGLE_SOURCE", "DEVELOPING", "MODERATE", "STRONG", "HIGHLY_CORROBORATED"
    );

    private static final int BREAKING_VELOCITY_WINDOW_HOURS = 3;

    private static final List<String> KNOWN_WIRE_PREFIXES = List.of(
            "reuters:", "reuters -", "pti:", "pti -", "ani:", "ani -",
            "afp:", "afp -", "ap:", "associated press:", "bloomberg:", "xinhua:", "tass:", "upi:"
    );

    private final CountryRegistry countryRegistry;
    private final GeographicKnowledgeRegistry knowledgeRegistry;
    private final GeographicRelevanceEngine relevanceEngine;
    private final PersonalizedPreferenceValidator preferenceValidator;

    public PersonalizedRelevanceEngine(
            CountryRegistry countryRegistry,
            GeographicKnowledgeRegistry knowledgeRegistry,
            GeographicRelevanceEngine relevanceEngine,
            PersonalizedPreferenceValidator preferenceValidator
    ) {
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
        this.knowledgeRegistry = (knowledgeRegistry != null) ? knowledgeRegistry : new GeographicKnowledgeRegistry();
        this.relevanceEngine = (relevanceEngine != null) ? relevanceEngine : new GeographicRelevanceEngine();
        this.preferenceValidator = (preferenceValidator != null)
                ? preferenceValidator
                : new PersonalizedPreferenceValidator(this.countryRegistry);
    }

    /**
     * Immutable neutral candidate produced before applying user personalization.
     * Shared candidate caches may hold CandidateArticle objects safely because they contain zero user state.
     */
    public record CandidateArticle(
            String id,
            String title,
            String summary,
            String canonicalUrl,
            String publisherDomain,
            String publisherName,
            String provider,
            Instant publishedAt,
            String publishedAtConfidence,
            Instant collectedAt,
            String sourceName,
            String language,
            String primaryCategory,
            String primaryCategoryDisplayName,
            List<String> secondaryCategories,
            String country,
            String countryCode,
            String stateProvince,
            String city,
            Double latitude,
            Double longitude,
            String geographicScope,
            boolean isSyndicated,
            String syndicationClusterId,
            int syndicationSourceCount,
            int corroborationCount,
            String corroborationStrength,
            Double publisherReliabilityScore,
            String breakingNewsState,
            boolean isBreaking,
            String clusterId,
            String clusterTitle,
            String clusterEvolutionState,
            Double eventImpactScore,
            EventCorrelationDto correlatedEvent
    ) {
        public CandidateArticle(
                String id,
                String title,
                String summary,
                String canonicalUrl,
                String publisherDomain,
                String publisherName,
                String provider,
                Instant publishedAt,
                String language,
                String primaryCategory,
                String primaryCategoryDisplayName,
                List<String> secondaryCategories,
                String country,
                String countryCode,
                String stateProvince,
                String city,
                Double latitude,
                Double longitude,
                String geographicScope,
                boolean isSyndicated,
                String syndicationClusterId,
                int syndicationSourceCount,
                int corroborationCount,
                String corroborationStrength,
                Double publisherReliabilityScore,
                String breakingNewsState,
                boolean isBreaking,
                String clusterId,
                String clusterTitle,
                String clusterEvolutionState,
                Double eventImpactScore,
                EventCorrelationDto correlatedEvent
        ) {
            this(id, title, summary, canonicalUrl, publisherDomain, publisherName, provider,
                    publishedAt, "EXACT", null, null, language,
                    primaryCategory, primaryCategoryDisplayName, secondaryCategories,
                    country, countryCode, stateProvince, city, latitude, longitude, geographicScope,
                    isSyndicated, syndicationClusterId, syndicationSourceCount, corroborationCount,
                    corroborationStrength, publisherReliabilityScore, breakingNewsState, isBreaking,
                    clusterId, clusterTitle, clusterEvolutionState, eventImpactScore, correlatedEvent);
        }
    }

    public record DiscoveryFilterCriteria(
            String country,
            String region,
            String city,
            String topic,
            String query,
            String minCorroboration,
            Boolean breakingOnly,
            Boolean developingOnly,
            String sortBy,
            String mode,
            boolean personalized,
            boolean deduplicate,
            Double contextLat,
            Double contextLon
    ) {}

    public record RankedDiscoveryResult(
            List<PersonalizedArticleDto> items,
            int deduplicatedCount,
            boolean personalizationApplied,
            boolean chronologicalOrderPreserved
    ) {}

    /**
     * Evaluates objective factual scores, applies explicit filters, deduplicates syndicated/cluster duplicates,
     * applies isolated personalization boosts (when enabled & non-latest), and sorts deterministically.
     */
    public RankedDiscoveryResult evaluateAndRank(
            List<CandidateArticle> rawCandidates,
            ValidatedPreferences prefs,
            DiscoveryFilterCriteria criteria,
            Instant referenceTime
    ) {
        if (rawCandidates == null || rawCandidates.isEmpty()) {
            boolean isLatest = criteria != null && "latest".equalsIgnoreCase(criteria.sortBy());
            return new RankedDiscoveryResult(Collections.emptyList(), 0, false, isLatest);
        }

        Instant now = (referenceTime != null) ? referenceTime : Instant.now();
        DiscoveryFilterCriteria safeCriteria = (criteria != null)
                ? criteria
                : new DiscoveryFilterCriteria(null, null, null, null, null, null, null, null, "ranked", "top_stories", true, true, null, null);

        boolean isLatest = "latest".equalsIgnoreCase(safeCriteria.sortBy())
                || "latest".equalsIgnoreCase(safeCriteria.mode());
        boolean personalizationActive = safeCriteria.personalized()
                && prefs != null
                && prefs.hasAnyPreferences()
                && !isLatest;

        // 1. Apply explicit discovery filters before deduplication & scoring
        List<CandidateArticle> filtered = new ArrayList<>();
        for (CandidateArticle candidate : rawCandidates) {
            if (matchesExplicitFilters(candidate, safeCriteria)) {
                filtered.add(candidate);
            }
        }

        if (filtered.isEmpty()) {
            return new RankedDiscoveryResult(Collections.emptyList(), 0, personalizationActive, isLatest);
        }

        // 2. Deduplicate same-URL, syndicated wire copies, and same-event duplicates
        List<CandidateArticle> uniqueCandidates;
        Map<String, List<String>> relatedDomainsMap = new HashMap<>();
        Map<String, Integer> collapsedCountMap = new HashMap<>();
        Map<String, WireAwareGroupStats> groupStatsMap = new HashMap<>();
        int deduplicatedCount = 0;

        if (safeCriteria.deduplicate()) {
            DeduplicationOutcome outcome = deduplicateCandidates(filtered, now);
            uniqueCandidates = outcome.representatives();
            relatedDomainsMap = outcome.relatedDomains();
            collapsedCountMap = outcome.collapsedCounts();
            groupStatsMap = outcome.groupStats();
            deduplicatedCount = outcome.totalCollapsed();
        } else {
            uniqueCandidates = filtered;
        }

        // Resolve active geographic target if explicit city/country passed
        CountryRegistry.CountryDefinition filterCountryDef = null;
        if (safeCriteria.country() != null && !safeCriteria.country().isBlank()) {
            filterCountryDef = countryRegistry.resolve(safeCriteria.country()).orElse(null);
        }
        String targetCountryCode = resolveTargetCountryCode(safeCriteria.country(), filterCountryDef);
        String explicitCity = (safeCriteria.city() != null && !safeCriteria.city().isBlank())
                ? safeCriteria.city().trim()
                : null;

        // 3. Score each unique candidate with strict separation of factualScore & personalizationBoost
        List<ScoredWrapper> scoredList = new ArrayList<>(uniqueCandidates.size());
        for (CandidateArticle c : uniqueCandidates) {
            WireAwareGroupStats groupStats = groupStatsMap.get(c.id());
            boolean pureSyndicatedWire = (groupStats != null && groupStats.allSyndicatedOrWire())
                    || (groupStats == null && (c.isSyndicated() || isKnownWireHeadline(c.title())));

            int effectiveCorroboration;
            String effectiveStrength;
            String effectiveBreakingState = (c.breakingNewsState() != null && !c.breakingNewsState().isBlank())
                    ? c.breakingNewsState()
                    : "NORMAL";
            boolean effectiveIsBreaking = c.isBreaking();

            if (pureSyndicatedWire) {
                // Wire copies represent a single originating wire report and must never inflate corroboration or breaking alerts
                effectiveCorroboration = 1;
                effectiveStrength = "SINGLE_SOURCE";
                if (c.correlatedEvent() == null) {
                    effectiveBreakingState = "NORMAL";
                    effectiveIsBreaking = false;
                }
            } else {
                effectiveCorroboration = Math.max(
                        c.corroborationCount(),
                        Math.max(1, relatedDomainsMap.getOrDefault(c.id(), Collections.emptyList()).size())
                );
                effectiveStrength = resolveCorroborationStrength(c.corroborationStrength(), effectiveCorroboration);

                if (groupStats != null && !"STABILIZING".equalsIgnoreCase(effectiveBreakingState)
                        && !"RESOLVED".equalsIgnoreCase(effectiveBreakingState)) {
                    int recentIndep = groupStats.recentIndependentCount3h();
                    double avgRel = groupStats.avgReliability();
                    boolean multiCountry = groupStats.distinctCountryCount() >= 2;
                    boolean hasEvent = c.correlatedEvent() != null || c.clusterId() != null;

                    if (recentIndep >= 5 && multiCountry && (avgRel >= 75.0 || hasEvent || c.isBreaking())) {
                        effectiveBreakingState = "MAJOR_DEVELOPING";
                        effectiveIsBreaking = true;
                    } else if ((recentIndep >= 3 && avgRel >= 70.0) || (c.correlatedEvent() != null && recentIndep >= 2)) {
                        if (!"MAJOR_DEVELOPING".equalsIgnoreCase(effectiveBreakingState)) {
                            effectiveBreakingState = "BREAKING";
                        }
                        effectiveIsBreaking = true;
                    } else if (recentIndep >= 2 && "NORMAL".equalsIgnoreCase(effectiveBreakingState)) {
                        effectiveBreakingState = "DEVELOPING";
                    }
                }
            }

            CandidateArticle effectiveCandidate = withBreakingSignals(c, effectiveBreakingState, effectiveIsBreaking);

            double factualScore = computeFactualScore(effectiveCandidate, effectiveCorroboration, effectiveStrength, now);
            String computedGeoScope = evaluateGeoScope(
                    effectiveCandidate,
                    explicitCity,
                    safeCriteria.region(),
                    filterCountryDef,
                    safeCriteria.country(),
                    targetCountryCode,
                    safeCriteria.contextLat(),
                    safeCriteria.contextLon()
            );

            RelevanceEvaluation eval = evaluatePersonalRelevance(
                    effectiveCandidate,
                    effectiveCorroboration,
                    effectiveStrength,
                    prefs,
                    safeCriteria,
                    filterCountryDef,
                    now
            );

            double boost = personalizationActive ? eval.personalizationBoost() : 0.0;
            double personalizedScore = round2(Math.min(1.0, factualScore + boost));

            List<String> relDomains = relatedDomainsMap.getOrDefault(c.id(),
                    c.publisherDomain() != null ? List.of(c.publisherDomain()) : Collections.emptyList());
            int wireCount = Math.max(c.syndicationSourceCount(), collapsedCountMap.getOrDefault(c.id(), 1));

            PersonalizedArticleDto dto = new PersonalizedArticleDto(
                    c.id(),
                    c.title(),
                    c.summary(),
                    c.canonicalUrl(),
                    c.publisherDomain(),
                    c.publisherName(),
                    c.provider(),
                    c.publishedAt(),
                    c.publishedAtConfidence() != null ? c.publishedAtConfidence() : "EXACT",
                    c.collectedAt(),
                    c.sourceName(),
                    c.language(),
                    c.primaryCategory(),
                    c.primaryCategoryDisplayName(),
                    c.country(),
                    c.countryCode(),
                    c.stateProvince(),
                    c.city(),
                    c.latitude(),
                    c.longitude(),
                    computedGeoScope,
                    // Immutable factual signals
                    effectiveCorroboration,
                    effectiveStrength,
                    c.publisherReliabilityScore(),
                    effectiveBreakingState,
                    effectiveIsBreaking,
                    c.clusterId(),
                    c.clusterTitle(),
                    c.clusterEvolutionState(),
                    c.eventImpactScore(),
                    c.correlatedEvent(),
                    wireCount,
                    relDomains,
                    factualScore,
                    // Isolated personalization overlay
                    boost,
                    personalizedScore,
                    eval.matchedInterests(),
                    eval.matchedCategories(),
                    eval.matchedRegions(),
                    eval.reasons()
            );

            int geoRank = explicitCity != null ? getLocalityRank(computedGeoScope) : 0;
            scoredList.add(new ScoredWrapper(dto, geoRank));
        }

        // 4. Deterministic sorting obeying strict invariants
        scoredList.sort((a, b) -> {
            if (isLatest) {
                // Latest News mode MUST preserve strict chronological ordering
                Instant tA = a.dto().publishedAt() != null ? a.dto().publishedAt() : Instant.EPOCH;
                Instant tB = b.dto().publishedAt() != null ? b.dto().publishedAt() : Instant.EPOCH;
                int tCmp = tB.compareTo(tA);
                if (tCmp != 0) return tCmp;
                return Double.compare(b.dto().factualScore(), a.dto().factualScore());
            }

            // Explicit city discovery: preserve LOCAL > REGIONAL > NATIONAL > UNCERTAIN hierarchy
            if (explicitCity != null && a.geoRank() != b.geoRank()) {
                return Integer.compare(a.geoRank(), b.geoRank());
            }

            // Mode-specific primary ordering
            if ("events".equalsIgnoreCase(safeCriteria.mode())) {
                boolean hasEvA = a.dto().clusterId() != null || a.dto().correlatedEvent() != null || a.dto().isBreaking();
                boolean hasEvB = b.dto().clusterId() != null || b.dto().correlatedEvent() != null || b.dto().isBreaking();
                if (hasEvA != hasEvB) return hasEvA ? -1 : 1;
            }

            double sA = a.dto().personalizedScore();
            double sB = b.dto().personalizedScore();
            int sCmp = Double.compare(sB, sA);
            if (sCmp != 0) return sCmp;

            int fCmp = Double.compare(b.dto().factualScore(), a.dto().factualScore());
            if (fCmp != 0) return fCmp;

            Instant tA = a.dto().publishedAt() != null ? a.dto().publishedAt() : Instant.EPOCH;
            Instant tB = b.dto().publishedAt() != null ? b.dto().publishedAt() : Instant.EPOCH;
            return tB.compareTo(tA);
        });

        List<PersonalizedArticleDto> sortedItems = scoredList.stream().map(ScoredWrapper::dto).toList();
        return new RankedDiscoveryResult(sortedItems, deduplicatedCount, personalizationActive, isLatest);
    }

    private record ScoredWrapper(PersonalizedArticleDto dto, int geoRank) {}

    private record RelevanceEvaluation(
            double personalizationBoost,
            List<String> matchedInterests,
            List<String> matchedCategories,
            List<String> matchedRegions,
            List<RelevanceReasonDto> reasons
    ) {}

    private record WireAwareGroupStats(
            boolean allSyndicatedOrWire,
            int recentIndependentCount3h,
            int distinctCountryCount,
            double avgReliability
    ) {}

    private record DeduplicationOutcome(
            List<CandidateArticle> representatives,
            Map<String, List<String>> relatedDomains,
            Map<String, Integer> collapsedCounts,
            Map<String, WireAwareGroupStats> groupStats,
            int totalCollapsed
    ) {}

    /**
     * Computes objective factual score in [0.0, 1.0]. Strictly free of user preference signals.
     */
    public double computeFactualScore(
            CandidateArticle c,
            int effectiveCorroboration,
            String effectiveStrength,
            Instant referenceTime
    ) {
        double recency = calculateRecencyScore(c.publishedAt(), referenceTime); // max 0.35
        double corr = calculateCorroborationScore(effectiveCorroboration, effectiveStrength); // max 0.25
        double eventSignal = calculateEventSignalScore(c); // max 0.25
        double pubReliability = calculateReliabilityContribution(c.publisherReliabilityScore()); // max 0.15

        return round2(Math.min(1.0, Math.max(0.0, recency + corr + eventSignal + pubReliability)));
    }

    private RelevanceEvaluation evaluatePersonalRelevance(
            CandidateArticle c,
            int effectiveCorroboration,
            String effectiveStrength,
            ValidatedPreferences prefs,
            DiscoveryFilterCriteria criteria,
            CountryRegistry.CountryDefinition filterCountryDef,
            Instant referenceTime
    ) {
        List<String> matchedInterests = new ArrayList<>();
        List<String> matchedCategories = new ArrayList<>();
        List<String> matchedRegions = new ArrayList<>();
        List<RelevanceReasonDto> reasons = new ArrayList<>();

        double boost = 0.0;
        String text = buildSearchableText(c);
        ProcessingCategory artCat = ProcessingCategory.fromString(c.primaryCategory());

        boolean hasPersonalPrefs = prefs != null && prefs.hasAnyPreferences();
        boolean isLatest = criteria != null && ("latest".equalsIgnoreCase(criteria.sortBy())
                || "latest".equalsIgnoreCase(criteria.mode()));
        boolean personalizationActive = criteria != null && criteria.personalized() && hasPersonalPrefs && !isLatest;

        if (hasPersonalPrefs && criteria != null && criteria.personalized()) {
            // A. Topic Interests (Phase 13E)
            Set<String> matchedDomains = new HashSet<>();
            for (NewsTopicCategory interest : prefs.interests()) {
                ProcessingCategory mappedProc = preferenceValidator.mapInterestToProcessingCategory(interest);
                boolean catMatch = (artCat != ProcessingCategory.GENERAL_NEWS && artCat == mappedProc)
                        || (c.secondaryCategories() != null && c.secondaryCategories().contains(mappedProc.name()));
                boolean keywordMatch = interest.matchesHeadline(text);

                if (catMatch || keywordMatch) {
                    matchedInterests.add(interest.getId());
                    matchedDomains.add(mappedProc.name());
                    reasons.add(new RelevanceReasonDto(
                            "TOPIC_MATCH",
                            "Matches your selected topic: " + interest.getLabel(),
                            catMatch
                                    ? "Article classification aligns with your interest in " + interest.getLabel() + "."
                                    : "Headline/summary contains verified signals for " + interest.getLabel() + ".",
                            RelevanceReasonDto.TYPE_PERSONALIZATION
                    ));
                }
            }

            // B. Preferred Canonical Categories (Phase 13M)
            for (ProcessingCategory prefCat : prefs.categories()) {
                boolean catMatch = (artCat == prefCat)
                        || (c.secondaryCategories() != null && c.secondaryCategories().contains(prefCat.name()));
                boolean kwMatch = !catMatch && matchesProcessingCategoryKeywords(text, prefCat);

                if (catMatch || kwMatch) {
                    matchedCategories.add(prefCat.name());
                    boolean alreadyCountedViaInterest = matchedDomains.contains(prefCat.name());
                    matchedDomains.add(prefCat.name());
                    if (!alreadyCountedViaInterest) {
                        reasons.add(new RelevanceReasonDto(
                                "CATEGORY_MATCH",
                                "Matches your preferred category: " + prefCat.getDisplayName(),
                                catMatch
                                        ? "Categorized under " + prefCat.getDisplayName() + "."
                                        : "Contains verified thematic keywords for " + prefCat.getDisplayName() + ".",
                                RelevanceReasonDto.TYPE_PERSONALIZATION
                        ));
                    }
                }
            }

            if (!matchedDomains.isEmpty()) {
                double topicBoost = matchedDomains.size() >= 2 ? 0.15 : 0.12;
                // Guardrail against double-counting when explicit topic filter matches the exact category
                if (criteria.topic() != null && !criteria.topic().isBlank() && !"ALL".equalsIgnoreCase(criteria.topic())) {
                    NewsTopicCategory explicitTopic = NewsTopicCategory.fromString(criteria.topic());
                    String explicitProc = preferenceValidator.mapInterestToProcessingCategory(explicitTopic).name();
                    if (matchedDomains.size() == 1 && (matchedDomains.contains(explicitProc) || matchedDomains.contains(criteria.topic().toUpperCase(Locale.ROOT)))) {
                        topicBoost = 0.05;
                    }
                }
                boost += topicBoost;
            }

            // C. Geographic Preferences (City > State/Region > Country)
            boolean cityMatched = false;
            for (String prefCity : prefs.cities()) {
                if (matchesCity(c, text, prefCity)) {
                    matchedRegions.add(prefCity);
                    if (!cityMatched) {
                        boost += 0.14;
                        cityMatched = true;
                        reasons.add(new RelevanceReasonDto(
                                "CITY_MATCH",
                                "Relevant to your selected city: " + prefCity,
                                "Article reports on or has verified coordinates in " + prefCity + ".",
                                RelevanceReasonDto.TYPE_PERSONALIZATION
                        ));
                    }
                }
            }

            boolean regionMatched = false;
            for (String prefRegion : prefs.regions()) {
                if (matchesStateOrRegion(c, text, prefRegion)) {
                    if (!matchedRegions.contains(prefRegion)) {
                        matchedRegions.add(prefRegion);
                    }
                    if (!cityMatched && !regionMatched) {
                        boost += 0.11;
                        regionMatched = true;
                        reasons.add(new RelevanceReasonDto(
                                "REGION_MATCH",
                                "Relevant to your selected region: " + prefRegion,
                                "Geographic locus or subject aligns with " + prefRegion + ".",
                                RelevanceReasonDto.TYPE_PERSONALIZATION
                        ));
                    }
                }
            }

            boolean countryMatched = false;
            for (String prefCountry : prefs.countryCodes()) {
                if (matchesCountry(c, text, prefCountry)) {
                    if (!matchedRegions.contains(prefCountry)) {
                        matchedRegions.add(prefCountry);
                    }
                    if (!countryMatched) {
                        boost += (!cityMatched && !regionMatched) ? 0.08 : 0.03;
                        countryMatched = true;
                        String displayName = countryRegistry.resolve(prefCountry)
                                .map(CountryRegistry.CountryDefinition::name)
                                .orElse(prefCountry);
                        reasons.add(new RelevanceReasonDto(
                                "COUNTRY_MATCH",
                                "Relevant to your selected region: " + displayName,
                                "Reporting covers " + displayName + " (" + prefCountry + ").",
                                RelevanceReasonDto.TYPE_PERSONALIZATION
                        ));
                    }
                }
            }

            // D. Developing Event Synergy Bonus (only if article also aligns with user's interest/geo)
            boolean isDevelopingOrBreaking = c.isBreaking()
                    || "ESCALATING".equalsIgnoreCase(c.clusterEvolutionState())
                    || "EMERGING".equalsIgnoreCase(c.clusterEvolutionState())
                    || "DEVELOPING".equalsIgnoreCase(c.breakingNewsState());

            if (isDevelopingOrBreaking && (!matchedDomains.isEmpty() || cityMatched || regionMatched || countryMatched)) {
                boost += 0.03;
            }
        }

        // E. Active Globe/Map Coordinate Proximity Context (even without saved prefs if personalized)
        if (criteria != null && criteria.personalized() && !isLatest
                && isValidCoordinatePair(criteria.contextLat(), criteria.contextLon())
                && isValidCoordinatePair(c.latitude(), c.longitude())) {
            double distKm = haversineKm(criteria.contextLat(), criteria.contextLon(), c.latitude(), c.longitude());
            if (distKm <= 250.0) {
                boost += 0.06;
                reasons.add(new RelevanceReasonDto(
                        "LOCAL_GEO_CONTEXT",
                        "Relevant to your active map view",
                        String.format(Locale.ROOT, "Geotagged %.0f km from current globe focus.", distKm),
                        RelevanceReasonDto.TYPE_PERSONALIZATION
                ));
            }
        }

        // F. Objective Factual Intelligence Reasons (Always truthful, added for clarity regardless of boost)
        if (c.isBreaking()) {
            reasons.add(new RelevanceReasonDto(
                    "BREAKING_NEWS",
                    "Breaking situation update",
                    "Detected in active breaking news velocity tracking (" + c.breakingNewsState() + ").",
                    RelevanceReasonDto.TYPE_FACTUAL_INTELLIGENCE
            ));
        } else if (c.clusterId() != null || c.correlatedEvent() != null
                || "ESCALATING".equalsIgnoreCase(c.clusterEvolutionState())
                || "EMERGING".equalsIgnoreCase(c.clusterEvolutionState())) {
            String detail = c.clusterTitle() != null
                    ? "Linked to incident cluster: " + c.clusterTitle()
                    : c.correlatedEvent() != null
                    ? "Correlated with physical hazard event: " + c.correlatedEvent().eventTitle()
                    : "Part of an active tracked development";
            reasons.add(new RelevanceReasonDto(
                    "DEVELOPING_EVENT",
                    "Part of a developing event",
                    detail,
                    RelevanceReasonDto.TYPE_FACTUAL_INTELLIGENCE
            ));
        }

        if (effectiveCorroboration >= 2) {
            reasons.add(new RelevanceReasonDto(
                    "MULTI_SOURCE_CORROBORATION",
                    "Covered by " + effectiveCorroboration + " independent publishers",
                    "Verified cross-outlet reporting (" + effectiveStrength + ").",
                    RelevanceReasonDto.TYPE_FACTUAL_INTELLIGENCE
            ));
        }

        double clampedBoost = personalizationActive ? round2(Math.min(0.35, Math.max(0.0, boost))) : 0.0;
        return new RelevanceEvaluation(
                clampedBoost,
                List.copyOf(matchedInterests),
                List.copyOf(matchedCategories),
                List.copyOf(matchedRegions),
                List.copyOf(reasons)
        );
    }

    private boolean matchesExplicitFilters(CandidateArticle c, DiscoveryFilterCriteria criteria) {
        String text = buildSearchableText(c);

        boolean isHierarchicalCityQuery = "geographic".equalsIgnoreCase(criteria.mode())
                && criteria.city() != null && !criteria.city().isBlank();

        if (isHierarchicalCityQuery) {
            CountryRegistry.CountryDefinition filterCountryDef = (criteria.country() != null && !criteria.country().isBlank())
                    ? countryRegistry.resolve(criteria.country()).orElse(null)
                    : null;
            String targetCode = resolveTargetCountryCode(criteria.country(), filterCountryDef);
            String scope = evaluateGeoScope(
                    c, criteria.city().trim(), criteria.region(), filterCountryDef,
                    criteria.country(), targetCode, criteria.contextLat(), criteria.contextLon()
            );
            boolean geoConnected = "LOCAL".equals(scope) || "REGIONAL".equals(scope) || "NATIONAL".equals(scope);
            if (!geoConnected) {
                return false;
            }
        } else {
            if (criteria.country() != null && !criteria.country().isBlank()) {
                if (!matchesCountry(c, text, criteria.country())) {
                    return false;
                }
            }

            if (criteria.region() != null && !criteria.region().isBlank()
                    && !"global".equalsIgnoreCase(criteria.region())) {
                if (!matchesStateOrRegion(c, text, criteria.region()) && !matchesCountry(c, text, criteria.region())) {
                    return false;
                }
            }

            if (criteria.city() != null && !criteria.city().isBlank()) {
                if (!matchesCity(c, text, criteria.city())) {
                    return false;
                }
            }
        }

        if (criteria.topic() != null && !criteria.topic().isBlank() && !"ALL".equalsIgnoreCase(criteria.topic())) {
            if (!matchesTopicOrCategory(c, text, criteria.topic())) {
                return false;
            }
        }

        if (criteria.query() != null && !criteria.query().isBlank()) {
            String qLower = criteria.query().trim().toLowerCase(Locale.ROOT);
            if (!text.toLowerCase(Locale.ROOT).contains(qLower)
                    && (c.publisherDomain() == null || !c.publisherDomain().toLowerCase(Locale.ROOT).contains(qLower))
                    && (c.country() == null || !c.country().toLowerCase(Locale.ROOT).contains(qLower))) {
                return false;
            }
        }

        if (Boolean.TRUE.equals(criteria.breakingOnly()) && !c.isBreaking()) {
            return false;
        }

        if (Boolean.TRUE.equals(criteria.developingOnly())) {
            boolean isDev = c.isBreaking()
                    || "DEVELOPING".equalsIgnoreCase(c.corroborationStrength())
                    || "MODERATE".equalsIgnoreCase(c.corroborationStrength())
                    || "STRONG".equalsIgnoreCase(c.corroborationStrength())
                    || "HIGHLY_CORROBORATED".equalsIgnoreCase(c.corroborationStrength())
                    || "EMERGING".equalsIgnoreCase(c.clusterEvolutionState())
                    || "ESCALATING".equalsIgnoreCase(c.clusterEvolutionState());
            if (!isDev) {
                return false;
            }
        }

        if (criteria.minCorroboration() != null && !criteria.minCorroboration().isBlank()
                && !"ALL".equalsIgnoreCase(criteria.minCorroboration())) {
            int requiredCount = switch (criteria.minCorroboration().trim().toUpperCase(Locale.ROOT)) {
                case "HIGHLY_CORROBORATED" -> 8;
                case "STRONG" -> 5;
                case "MODERATE" -> 3;
                case "DEVELOPING" -> 2;
                case "SINGLE_SOURCE" -> 1;
                default -> 0;
            };
            if (c.corroborationCount() < requiredCount) {
                return false;
            }
        }

        return true;
    }

    /**
     * Deduplicates exact canonical URLs, syndicated wire groups, same-cluster duplicates,
     * and high-similarity headlines while preserving primary publisher attribution and URL.
     */
    private DeduplicationOutcome deduplicateCandidates(List<CandidateArticle> candidates, Instant referenceTime) {
        Instant now = (referenceTime != null) ? referenceTime : Instant.now();
        List<CandidateArticle> ordered = new ArrayList<>(candidates);
        // Prefer richer metadata / non-syndicated originals / higher reliability as cluster representative
        ordered.sort((a, b) -> {
            if (a.isSyndicated() != b.isSyndicated()) {
                return a.isSyndicated() ? 1 : -1;
            }
            double relA = a.publisherReliabilityScore() != null ? a.publisherReliabilityScore() : 60.0;
            double relB = b.publisherReliabilityScore() != null ? b.publisherReliabilityScore() : 60.0;
            int relCmp = Double.compare(relB, relA);
            if (relCmp != 0) return relCmp;
            Instant tA = a.publishedAt() != null ? a.publishedAt() : Instant.EPOCH;
            Instant tB = b.publishedAt() != null ? b.publishedAt() : Instant.EPOCH;
            return tB.compareTo(tA);
        });

        List<CandidateArticle> representatives = new ArrayList<>();
        List<Set<String>> repTokens = new ArrayList<>();
        Map<String, List<String>> relatedDomains = new HashMap<>();
        Map<String, Integer> collapsedCounts = new HashMap<>();
        Map<String, List<CandidateArticle>> groupMembers = new HashMap<>();
        Set<String> seenUrls = new HashSet<>();
        Map<String, Integer> seenSyndicationClusters = new HashMap<>();
        Map<String, Integer> seenEventClusters = new HashMap<>();
        int totalCollapsed = 0;

        for (CandidateArticle candidate : ordered) {
            String normUrl = normalizeUrl(candidate.canonicalUrl());
            if (normUrl != null && !seenUrls.add(normUrl)) {
                totalCollapsed++;
                continue;
            }

            Integer matchIdx = null;
            // 1. Check syndication cluster match
            if (candidate.syndicationClusterId() != null && !candidate.syndicationClusterId().isBlank()) {
                matchIdx = seenSyndicationClusters.get(candidate.syndicationClusterId());
            }

            // 2. Check event cluster match (avoid duplicating articles from the exact same event cluster)
            if (matchIdx == null && candidate.clusterId() != null && !candidate.clusterId().isBlank()) {
                matchIdx = seenEventClusters.get(candidate.clusterId());
            }

            // 3. Check headline token similarity for wire copy / syndicated near-duplicates
            Set<String> tokens = extractSignificantTokens(candidate.title());
            if (matchIdx == null) {
                for (int i = 0; i < representatives.size(); i++) {
                    if (areHeadlinesSimilar(tokens, repTokens.get(i))) {
                        matchIdx = i;
                        break;
                    }
                }
            }

            if (matchIdx != null) {
                CandidateArticle rep = representatives.get(matchIdx);
                List<String> domains = relatedDomains.computeIfAbsent(rep.id(), k -> new ArrayList<>());
                if (candidate.publisherDomain() != null && !domains.contains(candidate.publisherDomain())) {
                    domains.add(candidate.publisherDomain());
                }
                collapsedCounts.merge(rep.id(), 1, Integer::sum);
                groupMembers.computeIfAbsent(rep.id(), k -> new ArrayList<>()).add(candidate);
                totalCollapsed++;
            } else {
                int newIdx = representatives.size();
                representatives.add(candidate);
                repTokens.add(tokens);
                List<String> domains = new ArrayList<>();
                if (candidate.publisherDomain() != null) {
                    domains.add(candidate.publisherDomain());
                }
                relatedDomains.put(candidate.id(), domains);
                collapsedCounts.put(candidate.id(), 1);
                groupMembers.put(candidate.id(), new ArrayList<>(List.of(candidate)));
                if (candidate.syndicationClusterId() != null && !candidate.syndicationClusterId().isBlank()) {
                    seenSyndicationClusters.put(candidate.syndicationClusterId(), newIdx);
                }
                if (candidate.clusterId() != null && !candidate.clusterId().isBlank()) {
                    seenEventClusters.put(candidate.clusterId(), newIdx);
                }
            }
        }

        Map<String, WireAwareGroupStats> groupStats = new HashMap<>();
        for (CandidateArticle rep : representatives) {
            List<CandidateArticle> members = groupMembers.getOrDefault(rep.id(), List.of(rep));
            groupStats.put(rep.id(), computeGroupStats(members, now));
        }

        return new DeduplicationOutcome(representatives, relatedDomains, collapsedCounts, groupStats, totalCollapsed);
    }

    private WireAwareGroupStats computeGroupStats(List<CandidateArticle> members, Instant now) {
        boolean allWire = true;
        Set<String> recentNonWireDomains = new HashSet<>();
        Set<String> distinctCountries = new HashSet<>();
        double relSum = 0.0;
        int relCount = 0;

        for (CandidateArticle m : members) {
            boolean wireMember = m.isSyndicated() || isKnownWireHeadline(m.title());
            if (!wireMember) {
                allWire = false;
                String dom = m.publisherDomain() != null ? m.publisherDomain().toLowerCase(Locale.ROOT) : m.id();
                if (m.publishedAt() != null
                        && Math.abs(Duration.between(m.publishedAt(), now).toMinutes()) <= BREAKING_VELOCITY_WINDOW_HOURS * 60L) {
                    recentNonWireDomains.add(dom);
                }
                if (m.countryCode() != null && !m.countryCode().isBlank()) {
                    distinctCountries.add(m.countryCode().trim().toUpperCase(Locale.ROOT));
                }
            }
            if (m.publisherReliabilityScore() != null) {
                relSum += m.publisherReliabilityScore();
                relCount++;
            }
        }
        double avgRel = relCount > 0 ? (relSum / relCount) : 60.0;
        return new WireAwareGroupStats(allWire, recentNonWireDomains.size(), distinctCountries.size(), avgRel);
    }

    private boolean isKnownWireHeadline(String title) {
        if (title == null || title.isBlank()) return false;
        String lower = title.trim().toLowerCase(Locale.ROOT);
        for (String prefix : KNOWN_WIRE_PREFIXES) {
            if (lower.startsWith(prefix)) return true;
        }
        return lower.contains("press trust of india") || lower.contains("asian news international");
    }

    private CandidateArticle withBreakingSignals(CandidateArticle c, String breakingState, boolean isBreaking) {
        if (Objects.equals(c.breakingNewsState(), breakingState) && c.isBreaking() == isBreaking) {
            return c;
        }
        return new CandidateArticle(
                c.id(), c.title(), c.summary(), c.canonicalUrl(), c.publisherDomain(), c.publisherName(),
                c.provider(), c.publishedAt(), c.publishedAtConfidence(), c.collectedAt(), c.sourceName(),
                c.language(), c.primaryCategory(), c.primaryCategoryDisplayName(), c.secondaryCategories(),
                c.country(), c.countryCode(), c.stateProvince(), c.city(), c.latitude(), c.longitude(),
                c.geographicScope(), c.isSyndicated(), c.syndicationClusterId(), c.syndicationSourceCount(),
                c.corroborationCount(), c.corroborationStrength(), c.publisherReliabilityScore(),
                breakingState, isBreaking, c.clusterId(), c.clusterTitle(), c.clusterEvolutionState(),
                c.eventImpactScore(), c.correlatedEvent()
        );
    }

    private String resolveTargetCountryCode(String countryInput, CountryRegistry.CountryDefinition countryDef) {
        if (countryDef != null) {
            return countryDef.code();
        }
        if (countryInput == null || countryInput.isBlank()) {
            return null;
        }
        Optional<GeographicKnowledgeRegistry.GeoPlace> known = knowledgeRegistry.lookup(countryInput);
        if (known.isPresent() && known.get().countryCode() != null) {
            return known.get().countryCode().toUpperCase(Locale.ROOT);
        }
        String trimmed = countryInput.trim();
        if (trimmed.length() == 2) {
            return trimmed.toUpperCase(Locale.ROOT);
        }
        return null;
    }

    private String evaluateGeoScope(
            CandidateArticle c,
            String explicitCity,
            String explicitRegion,
            CountryRegistry.CountryDefinition countryDef,
            String rawCountryName,
            String targetCountryCode,
            Double targetLat,
            Double targetLon
    ) {
        if (explicitCity == null) {
            return (c.geographicScope() != null && !c.geographicScope().isBlank()) ? c.geographicScope() : "UNCERTAIN";
        }

        boolean countryConflict = targetCountryCode != null
                && c.countryCode() != null
                && !c.countryCode().isBlank()
                && !targetCountryCode.equalsIgnoreCase(c.countryCode());

        String resolvedCountryName = countryDef != null
                ? countryDef.name()
                : (rawCountryName != null && !rawCountryName.isBlank() ? rawCountryName : targetCountryCode);

        com.earthpulse.api.news.dto.NewsArticleDto temp = new com.earthpulse.api.news.dto.NewsArticleDto(
                c.id(), c.title(), c.canonicalUrl(), null, c.publisherDomain(), null,
                c.publishedAt(), null, c.language(), c.countryCode(), c.primaryCategory(),
                c.latitude(), c.longitude(), c.city()
        );
        GeographicRelevanceEngine.RelevanceResult headlineEval = relevanceEngine.evaluateRelevance(
                temp,
                explicitCity,
                explicitRegion,
                resolvedCountryName,
                targetCountryCode
        );

        String text = buildSearchableText(c);
        boolean structuredCityMatch = !countryConflict && matchesStructuredCityOrAlias(c.city(), explicitCity);
        boolean headlineCityMention = matchesHeadlineCityOrAlias(text, explicitCity);
        boolean nearCityCoords = !countryConflict
                && c.city() != null && !c.city().isBlank()
                && isValidCoordinatePair(targetLat, targetLon)
                && isValidCoordinatePair(c.latitude(), c.longitude())
                && haversineKm(targetLat, targetLon, c.latitude(), c.longitude()) <= 80.0;

        if (headlineEval.matchedSignals().contains("CONFLICTING_GEOGRAPHY")) {
            return "UNCERTAIN";
        }
        if (headlineEval.tier() == GeographicRelevanceEngine.RelevanceTier.NATIONAL
                && (headlineEval.matchedSignals().stream().anyMatch(s -> s.startsWith("MULTI_CITY_ROUNDUP") || s.startsWith("DATELINE_NATIONAL_OVERRIDE")))) {
            return "NATIONAL";
        }
        if (!countryConflict && headlineEval.tier() == GeographicRelevanceEngine.RelevanceTier.LOCAL) {
            return "LOCAL";
        }
        if (structuredCityMatch || nearCityCoords) {
            return "LOCAL";
        }
        if (headlineCityMention && !countryConflict && c.countryCode() == null) {
            return "LOCAL";
        }
        if (!countryConflict && headlineEval.tier() == GeographicRelevanceEngine.RelevanceTier.REGIONAL) {
            return "REGIONAL";
        }
        if (!countryConflict && explicitRegion != null && !explicitRegion.isBlank()
                && !explicitRegion.equalsIgnoreCase(explicitCity)
                && matchesStateOrRegion(c, text, explicitRegion)) {
            return "REGIONAL";
        }
        if (targetCountryCode != null && targetCountryCode.equalsIgnoreCase(c.countryCode())) {
            return "NATIONAL";
        }
        if (!countryConflict && resolvedCountryName != null && !resolvedCountryName.isBlank()
                && matchesCountry(c, text, resolvedCountryName)) {
            return "NATIONAL";
        }
        if (headlineCityMention) {
            // Foreign article directly mentioning target city (e.g. Guardian reporting on New York)
            return "LOCAL";
        }
        return "UNCERTAIN";
    }

    private boolean matchesStructuredCityOrAlias(String articleCity, String targetCity) {
        if (articleCity == null || articleCity.isBlank() || targetCity == null || targetCity.isBlank()) {
            return false;
        }
        String artClean = articleCity.trim().toLowerCase(Locale.ROOT);
        for (String alias : relevanceEngine.getAliases(targetCity)) {
            if (artClean.equals(alias) || artClean.contains(alias)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesHeadlineCityOrAlias(String text, String targetCity) {
        if (text == null || text.isBlank() || targetCity == null || targetCity.isBlank()) {
            return false;
        }
        for (String alias : relevanceEngine.getAliases(targetCity)) {
            if (GeographicRelevanceEngine.containsWord(text, alias)) {
                return true;
            }
        }
        return false;
    }

    private static final Map<String, String> CATEGORY_ALIAS_TO_CANONICAL = Map.ofEntries(
            Map.entry("POLITICS", "POLITICS_GOVERNMENT"),
            Map.entry("POLITICS_GOVERNMENT", "POLITICS_GOVERNMENT"),
            Map.entry("POLITICS & GOVT", "POLITICS_GOVERNMENT"),
            Map.entry("POLITICS & GOVERNMENT", "POLITICS_GOVERNMENT"),
            Map.entry("ECONOMY", "BUSINESS_ECONOMY"),
            Map.entry("BUSINESS_ECONOMY", "BUSINESS_ECONOMY"),
            Map.entry("BUSINESS & ECONOMY", "BUSINESS_ECONOMY"),
            Map.entry("FINANCE", "BANKING_FINANCE"),
            Map.entry("BANKING_FINANCE", "BANKING_FINANCE"),
            Map.entry("FINANCE & BANKING", "BANKING_FINANCE"),
            Map.entry("BANKING & FINANCE", "BANKING_FINANCE"),
            Map.entry("TECH", "TECHNOLOGY_AI"),
            Map.entry("TECHNOLOGY_AI", "TECHNOLOGY_AI"),
            Map.entry("TECHNOLOGY & AI", "TECHNOLOGY_AI"),
            Map.entry("SCIENCE", "SCIENCE_SPACE"),
            Map.entry("SCIENCE_SPACE", "SCIENCE_SPACE"),
            Map.entry("SCIENCE & SPACE", "SCIENCE_SPACE"),
            Map.entry("HEALTH", "HEALTH"),
            Map.entry("PUBLIC HEALTH", "HEALTH"),
            Map.entry("ENVIRONMENT", "ENVIRONMENT_CLIMATE"),
            Map.entry("ENVIRONMENT_CLIMATE", "ENVIRONMENT_CLIMATE"),
            Map.entry("CLIMATE_ENVIRONMENT", "ENVIRONMENT_CLIMATE"),
            Map.entry("CLIMATE & ENVIRONMENT", "ENVIRONMENT_CLIMATE"),
            Map.entry("ENVIRONMENT & CLIMATE", "ENVIRONMENT_CLIMATE"),
            Map.entry("DISASTER", "DISASTERS_ACCIDENTS"),
            Map.entry("DISASTERS_ACCIDENTS", "DISASTERS_ACCIDENTS"),
            Map.entry("DISASTERS & ACCIDENTS", "DISASTERS_ACCIDENTS"),
            Map.entry("DISASTERS & EMERGENCY", "DISASTERS_ACCIDENTS"),
            Map.entry("DISASTERS & SAFETY", "DISASTERS_ACCIDENTS"),
            Map.entry("GEOPOLITICS", "GEOPOLITICS_DEFENSE"),
            Map.entry("GEOPOLITICS_DEFENSE", "GEOPOLITICS_DEFENSE"),
            Map.entry("GEOPOLITICS & DEFENSE", "GEOPOLITICS_DEFENSE"),
            Map.entry("ENERGY", "ENERGY_INFRASTRUCTURE"),
            Map.entry("ENERGY_INFRASTRUCTURE", "ENERGY_INFRASTRUCTURE"),
            Map.entry("ENERGY & INFRASTRUCTURE", "ENERGY_INFRASTRUCTURE"),
            Map.entry("ENERGY & INFRA", "ENERGY_INFRASTRUCTURE"),
            Map.entry("EDUCATION", "EDUCATION"),
            Map.entry("SPORTS", "SPORTS"),
            Map.entry("ENTERTAINMENT", "ENTERTAINMENT"),
            Map.entry("CRIME", "CRIME_PUBLIC_SAFETY"),
            Map.entry("CRIME_PUBLIC_SAFETY", "CRIME_PUBLIC_SAFETY"),
            Map.entry("CRIME & PUBLIC SAFETY", "CRIME_PUBLIC_SAFETY"),
            Map.entry("CRIME & LAW", "CRIME_PUBLIC_SAFETY")
    );

    public static String canonicalizeCategoryToken(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return null;
        }
        String clean = rawCategory.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(clean)) {
            return null;
        }
        String mapped = CATEGORY_ALIAS_TO_CANONICAL.get(clean);
        if (mapped != null) {
            return mapped;
        }
        ProcessingCategory procCat = ProcessingCategory.fromString(clean);
        if (procCat != ProcessingCategory.GENERAL_NEWS) {
            return procCat.getId();
        }
        return clean;
    }

    private boolean matchesTopicOrCategory(CandidateArticle c, String text, String topicOrCat) {
        String clean = topicOrCat.trim().toUpperCase(Locale.ROOT);
        String canonicalTarget = canonicalizeCategoryToken(clean);
        if (canonicalTarget == null) {
            return true;
        }

        String primaryCanonical = canonicalizeCategoryToken(c.primaryCategory());
        if (primaryCanonical != null && (primaryCanonical.equalsIgnoreCase(canonicalTarget)
                || (c.primaryCategory() != null && c.primaryCategory().equalsIgnoreCase(clean)))) {
            return true;
        }

        if (c.secondaryCategories() != null) {
            for (String sc : c.secondaryCategories()) {
                String scCanonical = canonicalizeCategoryToken(sc);
                if (clean.equalsIgnoreCase(sc) || canonicalTarget.equalsIgnoreCase(scCanonical)) {
                    return true;
                }
            }
        }

        // Only fall back to keyword matching when the article lacks a concrete primary classification
        boolean hasConcreteCategory = c.primaryCategory() != null
                && !c.primaryCategory().isBlank()
                && !"GENERAL_NEWS".equalsIgnoreCase(c.primaryCategory().trim());
        if (hasConcreteCategory) {
            return false;
        }

        NewsTopicCategory topicCat = NewsTopicCategory.fromString(clean);
        if (topicCat != NewsTopicCategory.ALL && topicCat.matchesHeadline(text)) {
            return true;
        }
        ProcessingCategory procCat = ProcessingCategory.fromString(canonicalTarget);
        return procCat != ProcessingCategory.GENERAL_NEWS && matchesProcessingCategoryKeywords(text, procCat);
    }

    private boolean matchesProcessingCategoryKeywords(String text, ProcessingCategory cat) {
        if (text == null || text.isBlank() || cat == null || cat == ProcessingCategory.GENERAL_NEWS) return false;
        String lower = " " + text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ") + " ";
        for (String kw : cat.getPrimaryKeywords()) {
            if (lower.contains(" " + kw.toLowerCase(Locale.ROOT) + " ")) return true;
        }
        int secHits = 0;
        for (String kw : cat.getSecondaryKeywords()) {
            if (lower.contains(" " + kw.toLowerCase(Locale.ROOT) + " ")) {
                secHits++;
                if (secHits >= 2 || kw.length() >= 6) return true;
            }
        }
        return false;
    }

    private boolean matchesCity(CandidateArticle c, String text, String city) {
        if (city == null || city.isBlank()) return false;
        List<String> aliases = relevanceEngine.getAliases(city);
        if (c.city() != null) {
            String artCity = c.city().trim().toLowerCase(Locale.ROOT);
            for (String alias : aliases) {
                if (artCity.equals(alias) || artCity.contains(alias)) {
                    return true;
                }
            }
        }
        // Check geographic knowledge registry distance if coordinates exist
        Optional<GeographicKnowledgeRegistry.GeoPlace> place = knowledgeRegistry.lookup(city);
        if (place.isPresent() && isValidCoordinatePair(place.get().latitude(), place.get().longitude())
                && isValidCoordinatePair(c.latitude(), c.longitude())) {
            if (haversineKm(place.get().latitude(), place.get().longitude(), c.latitude(), c.longitude()) <= 60.0) {
                return true;
            }
        }
        // Fallback: text mention of city or alias
        for (String alias : aliases) {
            if (GeographicRelevanceEngine.containsWord(text, alias)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesStateOrRegion(CandidateArticle c, String text, String region) {
        if (region == null || region.isBlank()) return false;
        String clean = region.trim().toLowerCase(Locale.ROOT);
        if (c.stateProvince() != null && c.stateProvince().trim().toLowerCase(Locale.ROOT).contains(clean)) {
            return true;
        }
        return GeographicRelevanceEngine.containsWord(text, clean);
    }

    private boolean matchesCountry(CandidateArticle c, String text, String countryInput) {
        if (countryInput == null || countryInput.isBlank()) return false;
        Optional<CountryRegistry.CountryDefinition> resolved = countryRegistry.resolve(countryInput);
        if (resolved.isPresent()) {
            CountryRegistry.CountryDefinition def = resolved.get();
            if (c.countryCode() != null && !c.countryCode().isBlank()) {
                return c.countryCode().equalsIgnoreCase(def.code());
            }
            if (c.country() != null && !c.country().isBlank()) {
                return c.country().equalsIgnoreCase(def.name());
            }
            // Only use text/subject heuristic when structured country metadata is absent
            return countryRegistry.isSubjectCountryMatch(text, def);
        }
        return c.countryCode() != null && c.countryCode().equalsIgnoreCase(countryInput.trim());
    }

    private double calculateRecencyScore(Instant publishedAt, Instant now) {
        if (publishedAt == null) return 0.05;
        long mins = Math.max(0L, Duration.between(publishedAt, now).toMinutes());
        if (mins <= 180) return 0.35;
        if (mins <= 720) return 0.28;
        if (mins <= 1440) return 0.20;
        if (mins <= 2880) return 0.12;
        if (mins <= 10080) return 0.05;
        return 0.02;
    }

    private double calculateCorroborationScore(int count, String strength) {
        if (count >= 5 || "HIGHLY_CORROBORATED".equalsIgnoreCase(strength) || "STRONG".equalsIgnoreCase(strength)) {
            return 0.25;
        }
        if (count >= 3 || "MODERATE".equalsIgnoreCase(strength)) {
            return 0.18;
        }
        if (count == 2 || "DEVELOPING".equalsIgnoreCase(strength)) {
            return 0.12;
        }
        return 0.04;
    }

    private double calculateEventSignalScore(CandidateArticle c) {
        double score = 0.0;
        if (c.correlatedEvent() != null) {
            score += "STRONG_MATCH".equalsIgnoreCase(c.correlatedEvent().confidence()) ? 0.15 : 0.10;
        } else if (c.clusterId() != null) {
            score += ("ESCALATING".equalsIgnoreCase(c.clusterEvolutionState())
                    || "EMERGING".equalsIgnoreCase(c.clusterEvolutionState())) ? 0.14 : 0.10;
        }
        if (c.isBreaking()) {
            score += 0.10;
        }
        return Math.min(0.25, score);
    }

    private double calculateReliabilityContribution(Double reliabilityScore) {
        double safeRel = (reliabilityScore != null) ? Math.min(100.0, Math.max(0.0, reliabilityScore)) : 60.0;
        return (safeRel / 100.0) * 0.15;
    }

    private String resolveCorroborationStrength(String existing, int count) {
        if (existing != null && CORROBORATION_TIERS.contains(existing.toUpperCase(Locale.ROOT))) {
            // Do not inflate existing strength label if count stays equal
            if (count <= 1) return existing.toUpperCase(Locale.ROOT);
        }
        if (count >= 8) return "HIGHLY_CORROBORATED";
        if (count >= 5) return "STRONG";
        if (count >= 3) return "MODERATE";
        if (count == 2) return "DEVELOPING";
        if (count == 1) return "SINGLE_SOURCE";
        return "UNCONFIRMED";
    }

    private int getLocalityRank(String scope) {
        if ("LOCAL".equalsIgnoreCase(scope)) return 1;
        if ("REGIONAL".equalsIgnoreCase(scope)) return 2;
        if ("NATIONAL".equalsIgnoreCase(scope)) return 3;
        return 4;
    }

    private String buildSearchableText(CandidateArticle c) {
        StringBuilder sb = new StringBuilder();
        if (c.title() != null) sb.append(c.title());
        if (c.summary() != null && !c.summary().isBlank()) {
            sb.append(' ').append(c.summary());
        }
        return sb.toString();
    }

    private String normalizeUrl(String url) {
        if (url == null || url.isBlank()) return null;
        return url.trim().toLowerCase(Locale.ROOT).replaceAll("[?#].*$", "");
    }

    private Set<String> extractSignificantTokens(String title) {
        if (title == null || title.isBlank()) return Collections.emptySet();
        String cleaned = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ");
        String[] words = cleaned.split("\\s+");
        Set<String> tokens = new HashSet<>();
        for (String w : words) {
            if (w.length() >= 4 && !STOP_WORDS.contains(w)) {
                tokens.add(w);
            }
        }
        return tokens;
    }

    private boolean areHeadlinesSimilar(Set<String> tokensA, Set<String> tokensB) {
        if (tokensA.isEmpty() || tokensB.isEmpty()) return false;
        int intersection = 0;
        for (String t : tokensA) {
            if (tokensB.contains(t)) intersection++;
        }
        int union = tokensA.size() + tokensB.size() - intersection;
        if (union == 0) return false;
        double jaccard = (double) intersection / union;
        return jaccard >= 0.55 || (intersection >= 4 && (double) intersection / Math.min(tokensA.size(), tokensB.size()) >= 0.70);
    }

    public static boolean isValidCoordinatePair(Double lat, Double lon) {
        if (lat == null || lon == null) return false;
        if (Double.isNaN(lat) || Double.isNaN(lon) || Double.isInfinite(lat) || Double.isInfinite(lon)) return false;
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return false;
        return !(lat == 0.0 && lon == 0.0);
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public List<String> getCityAliases(String city) {
        return relevanceEngine.getAliases(city);
    }

    public Optional<GeographicKnowledgeRegistry.GeoPlace> lookupGeoPlace(String name) {
        return knowledgeRegistry.lookup(name);
    }

    public Optional<GeographicKnowledgeRegistry.GeoPlace> lookupCountryByCode(String code) {
        return knowledgeRegistry.lookupCountryByCode(code);
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
