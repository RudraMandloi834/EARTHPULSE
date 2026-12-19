package com.earthpulse.api.publisher.service;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.dto.*;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherHealthCheckEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.*;
import com.earthpulse.api.publisher.repository.PublisherHealthCheckRepository;
import com.earthpulse.api.publisher.repository.PublisherPolicyCheckRepository;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Core orchestrator for publisher registration, filtering, source discovery,
 * policy evaluation, health monitoring, and administrative status management.
 */
@Service
public class PublisherRegistryService {

    private static final Logger log = LoggerFactory.getLogger(PublisherRegistryService.class);

    private final PublisherRepository publisherRepository;
    private final PublisherSourceRepository sourceRepository;
    private final PublisherPolicyCheckRepository policyCheckRepository;
    private final PublisherHealthCheckRepository healthCheckRepository;
    private final SafeUrlValidator safeUrlValidator;
    private final SourcePolicyEngine policyEngine;
    private final FeedAutodiscoveryService autodiscoveryService;
    private final SourceHealthMonitor healthMonitor;
    private final PublisherSeedCatalog seedCatalog;
    private final PublisherRegistryProperties properties;

    public PublisherRegistryService(
            PublisherRepository publisherRepository,
            PublisherSourceRepository sourceRepository,
            PublisherPolicyCheckRepository policyCheckRepository,
            PublisherHealthCheckRepository healthCheckRepository,
            SafeUrlValidator safeUrlValidator,
            SourcePolicyEngine policyEngine,
            FeedAutodiscoveryService autodiscoveryService,
            SourceHealthMonitor healthMonitor,
            PublisherSeedCatalog seedCatalog,
            PublisherRegistryProperties properties
    ) {
        this.publisherRepository = publisherRepository;
        this.sourceRepository = sourceRepository;
        this.policyCheckRepository = policyCheckRepository;
        this.healthCheckRepository = healthCheckRepository;
        this.safeUrlValidator = safeUrlValidator;
        this.policyEngine = policyEngine;
        this.autodiscoveryService = autodiscoveryService;
        this.healthMonitor = healthMonitor;
        this.seedCatalog = seedCatalog;
        this.properties = properties;
    }

    @PostConstruct
    @Transactional
    public void initSeedCatalogue() {
        if (!properties.isSeedCatalogueEnabled()) {
            return;
        }

        try {
            // Reconcile the curated catalogue instead of only seeding an empty registry.
            // Fresh production databases already contain the three publishers inserted by
            // migration V9, which previously caused the entire curated catalogue to be skipped.
            log.info("Reconciling curated publisher seed catalogue...");
            List<PublisherSeedCatalog.SeedPublisher> seeds = seedCatalog.getCuratedSeeds();
            int seeded = 0;
            int feedsAdded = 0;
            for (PublisherSeedCatalog.SeedPublisher seed : seeds) {
                try {
                    Optional<PublisherEntity> existing = publisherRepository
                            .findByCanonicalDomainWithSources(seed.canonicalDomain());
                    if (existing.isPresent()) {
                        // An existing publisher may have gained curated feeds since it was
                        // first seeded (for example a sports section feed). Add only the
                        // missing URLs; never duplicate or remove existing sources.
                        PublisherEntity publisher = existing.get();
                        int added = addMissingSources(publisher, seed.sources());
                        if (added > 0) {
                            verifySeededPublisherPolicy(publisher);
                            publisherRepository.save(publisher);
                            feedsAdded += added;
                            log.info("Added {} curated feed(s) to existing publisher {}.",
                                    added, seed.canonicalDomain());
                        }
                        continue;
                    }

                    PublisherEntity publisher = new PublisherEntity(
                            seed.name(),
                            seed.canonicalDomain(),
                            seed.websiteUrl(),
                            seed.country(),
                            seed.countryCode(),
                            seed.region(),
                            seed.language(),
                            seed.publisherType(),
                            seed.coverageScope(),
                            seed.topicCategories()
                    );

                    for (PublisherSeedCatalog.SeedSource src : seed.sources()) {
                        PublisherSourceEntity sourceEntity = new PublisherSourceEntity(
                                publisher,
                                src.name(),
                                src.type(),
                                src.url(),
                                src.category()
                        );
                        publisher.addSource(sourceEntity);
                    }

                    PublisherEntity saved = publisherRepository.save(publisher);

                    // Run the existing policy engine deterministically (no live network calls
                    // during application startup). Curated official syndication feeds become
                    // ALLOWED immediately so they are polled on the next collection run;
                    // unverified domains stay UNCERTAIN until an explicit admin recheck.
                    verifySeededPublisherPolicy(saved != null ? saved : publisher);
                    seeded++;
                } catch (Exception seedError) {
                    // One malformed/unavailable seed must never abort the rest of the catalogue.
                    log.warn("Failed to seed publisher {}: {}", seed.canonicalDomain(), seedError.getMessage());
                }
            }
            log.info("Curated seed catalogue reconciled: {} total, {} newly added, {} feed(s) added.",
                    seeds.size(), seeded, feedsAdded);
        } catch (Exception e) {
            log.error("Failed to reconcile seed catalogue: {}", e.getMessage(), e);
        }
    }

    /**
     * Applies the existing source-policy engine to a freshly seeded publisher and its feeds.
     * The assessment is deterministic: curated official syndication domains are classified
     * ALLOWED, while unverified domains remain UNCERTAIN. This keeps startup fast and avoids
     * blocking application boot on remote robots.txt fetches.
     */
    /** Adds curated seed feeds not yet registered for an existing publisher. */
    private int addMissingSources(PublisherEntity publisher, List<PublisherSeedCatalog.SeedSource> seeds) {
        int added = 0;
        for (PublisherSeedCatalog.SeedSource src : seeds) {
            if (src == null || src.url() == null || src.url().isBlank()) {
                continue;
            }
            if (sourceRepository.existsByPublisherIdAndSourceUrl(publisher.getId(), src.url())) {
                continue;
            }
            PublisherSourceEntity sourceEntity = new PublisherSourceEntity(
                    publisher, src.name(), src.type(), src.url(), src.category());
            publisher.addSource(sourceEntity);
            added++;
        }
        return added;
    }

    private void verifySeededPublisherPolicy(PublisherEntity publisher) {
        SourcePolicyEngine.PolicyAssessmentResult domainPolicy =
                policyEngine.evaluatePolicyForRobots(publisher, null, "", null);
        policyEngine.recordPolicyCheck(publisher, null, domainPolicy);

        for (PublisherSourceEntity source : publisher.getSources()) {
            SourcePolicyEngine.PolicyAssessmentResult sourcePolicy =
                    policyEngine.evaluatePolicyForRobots(publisher, source, "", null);
            policyEngine.recordPolicyCheck(publisher, source, sourcePolicy);
        }

        publisherRepository.save(publisher);
    }

    /**
     * Lists publishers with multi-attribute filtering and pagination.
     */
    @Transactional(readOnly = true)
    public PagedResponse<PublisherDto> getPublishers(
            String country,
            String countryCode,
            String region,
            String publisherType,
            String eligibility,
            String health,
            Boolean active,
            String category,
            String q,
            int page,
            int size,
            String sortBy,
            String sortDir
    ) {
        Sort sort = createSort(sortBy, sortDir);
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(100, size)), sort);

        Specification<PublisherEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (country != null && !country.isBlank()) {
                predicates.add(cb.equal(cb.lower(root.get("country")), country.trim().toLowerCase(Locale.ROOT)));
            }
            if (countryCode != null && !countryCode.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("countryCode")), countryCode.trim().toUpperCase(Locale.ROOT)));
            }
            if (region != null && !region.isBlank()) {
                predicates.add(cb.equal(cb.lower(root.get("region")), region.trim().toLowerCase(Locale.ROOT)));
            }
            if (publisherType != null && !publisherType.isBlank() && !"ALL".equalsIgnoreCase(publisherType)) {
                PublisherType pt = PublisherType.fromKey(publisherType);
                predicates.add(cb.equal(root.get("publisherType"), pt));
            }
            if (eligibility != null && !eligibility.isBlank() && !"ALL".equalsIgnoreCase(eligibility)) {
                PolicyEligibility pe = PolicyEligibility.fromKey(eligibility);
                predicates.add(cb.equal(root.get("eligibilityStatus"), pe));
            }
            if (health != null && !health.isBlank() && !"ALL".equalsIgnoreCase(health)) {
                HealthStatus hs = HealthStatus.fromKey(health);
                predicates.add(cb.equal(root.get("healthStatus"), hs));
            }
            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            if (category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category)) {
                predicates.add(cb.like(cb.lower(root.get("topicCategories")), "%" + category.trim().toLowerCase(Locale.ROOT) + "%"));
            }
            if (q != null && !q.isBlank()) {
                String search = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), search),
                        cb.like(cb.lower(root.get("canonicalDomain")), search)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<PublisherEntity> pageResult = publisherRepository.findAll(spec, pageable);
        return PagedResponse.from(pageResult.map(PublisherDto::fromEntity));
    }

    /**
     * Retrieves full publisher by ID.
     */
    @Transactional(readOnly = true)
    public Optional<PublisherDto> getPublisherById(UUID id) {
        return publisherRepository.findById(id).map(PublisherDto::fromEntity);
    }

    /**
     * Retrieves all sources belonging to a publisher.
     */
    @Transactional(readOnly = true)
    public List<PublisherSourceDto> getSourcesByPublisherId(UUID publisherId) {
        if (!publisherRepository.existsById(publisherId)) {
            throw new ResourceNotFoundException("Publisher not found with id: " + publisherId);
        }
        return sourceRepository.findByPublisherId(publisherId).stream()
                .map(PublisherSourceDto::fromEntity)
                .toList();
    }

    /**
     * Retrieves health status and recent check results for a publisher.
     */
    @Transactional(readOnly = true)
    public PublisherHealthDto getPublisherHealth(UUID publisherId) {
        PublisherEntity publisher = publisherRepository.findById(publisherId)
                .orElseThrow(() -> new ResourceNotFoundException("Publisher not found with id: " + publisherId));

        List<PublisherSourceEntity> sources = sourceRepository.findByPublisherId(publisherId);
        List<PublisherHealthDto.SourceHealthItemDto> items = new ArrayList<>();

        for (PublisherSourceEntity src : sources) {
            List<PublisherHealthCheckEntity> checks = healthCheckRepository.findBySourceIdOrderByCheckedAtDesc(
                    src.getId(), PageRequest.of(0, 1)
            );
            PublisherHealthCheckEntity lastCheck = checks.isEmpty() ? null : checks.get(0);

            items.add(new PublisherHealthDto.SourceHealthItemDto(
                    src.getId(),
                    src.getSourceName(),
                    src.getSourceType(),
                    src.getSourceUrl(),
                    src.getHealthStatus(),
                    src.getLastCheckedAt(),
                    src.getLastSuccessAt(),
                    src.getFailureCount(),
                    src.isInCooldown(),
                    src.getCooldownUntil(),
                    lastCheck != null ? lastCheck.getHttpStatus() : null,
                    lastCheck != null ? lastCheck.getResponseTimeMs() : null,
                    lastCheck != null ? lastCheck.getErrorMessage() : null
            ));
        }

        return new PublisherHealthDto(
                publisher.getId(),
                publisher.getName(),
                publisher.getCanonicalDomain(),
                publisher.getHealthStatus(),
                publisher.getLastHealthCheckAt(),
                items
        );
    }

    /**
     * Calculates aggregate metrics across the publisher registry.
     */
    @Transactional(readOnly = true)
    public PublisherSummaryDto getSummary() {
        long totalPublishers = publisherRepository.count();
        long activePublishers = publisherRepository.countByActive(true);
        long allowedPublishers = publisherRepository.countByEligibilityStatus(PolicyEligibility.ALLOWED);
        long restrictedPublishers = publisherRepository.countByEligibilityStatus(PolicyEligibility.RESTRICTED);
        long uncertainPublishers = publisherRepository.countByEligibilityStatus(PolicyEligibility.UNCERTAIN);

        long healthySources = sourceRepository.countByHealthStatus(HealthStatus.HEALTHY);
        long unavailableSources = sourceRepository.countByHealthStatus(HealthStatus.UNAVAILABLE);

        // Aggregate by Country
        Map<String, Long> byCountry = new LinkedHashMap<>();
        for (Object[] row : publisherRepository.countPublishersByCountry()) {
            if (row != null && row.length >= 2 && row[0] != null) {
                byCountry.put((String) row[0], (Long) row[1]);
            }
        }

        // Aggregate by Method
        Map<String, Long> byMethod = new LinkedHashMap<>();
        for (Object[] row : sourceRepository.countSourcesByMethod()) {
            if (row != null && row.length >= 2 && row[0] != null) {
                AccessMethod method = (AccessMethod) row[0];
                byMethod.put(method.getKey(), (Long) row[1]);
            }
        }

        return new PublisherSummaryDto(
                totalPublishers,
                activePublishers,
                allowedPublishers,
                restrictedPublishers,
                uncertainPublishers,
                healthySources,
                unavailableSources,
                byCountry,
                byMethod
        );
    }

    /**
     * Runs controlled publisher discovery for a domain or URL.
     */
    @Transactional
    public DiscoverPublisherRequest.DiscoveryResult discoverPublisher(DiscoverPublisherRequest request) {
        SafeUrlValidator.UrlValidationResult safeUrl = safeUrlValidator.validateAndNormalize(request.domainOrUrl());
        if (!safeUrl.valid()) {
            throw new IllegalArgumentException("Invalid domain or URL: " + safeUrl.failureReason());
        }

        String domain = safeUrl.canonicalDomain();
        String websiteUrl = safeUrl.normalizedUrl();
        String name = (request.name() != null && !request.name().isBlank())
                ? request.name().trim()
                : capitalizeDomain(domain);

        // 1. Check if publisher already exists
        Optional<PublisherEntity> existingOpt = publisherRepository.findByCanonicalDomain(domain);
        PublisherEntity publisher = existingOpt.orElseGet(() -> new PublisherEntity(
                name,
                domain,
                websiteUrl,
                request.country() != null ? request.country() : "International",
                request.countryCode() != null ? request.countryCode() : "GLOBAL",
                request.region(),
                "en",
                request.publisherType() != null ? request.publisherType() : PublisherType.DIGITAL_NATIVE,
                request.coverageScope() != null ? request.coverageScope() : CoverageScope.NATIONAL,
                request.topicCategories() != null ? request.topicCategories() : "General"
        ));

        // 2. Discover feeds from HTML
        List<FeedAutodiscoveryService.DiscoveredFeedCandidate> discoveredFeeds =
                autodiscoveryService.discoverFeedsFromHtml(websiteUrl);

        List<DiscoverPublisherRequest.DiscoveredSourceItem> sourceItems = new ArrayList<>();

        // 3. Evaluate policy for domain
        SourcePolicyEngine.PolicyAssessmentResult domainPolicy = policyEngine.assessPolicy(publisher, null);

        for (FeedAutodiscoveryService.DiscoveredFeedCandidate feed : discoveredFeeds) {
            PublisherSourceEntity sourceEntity = new PublisherSourceEntity(
                    publisher,
                    feed.title(),
                    feed.method(),
                    feed.url(),
                    feed.category()
            );

            SourcePolicyEngine.PolicyAssessmentResult feedPolicy = policyEngine.assessPolicy(publisher, sourceEntity);
            sourceItems.add(new DiscoverPublisherRequest.DiscoveredSourceItem(
                    feed.title(),
                    feed.method(),
                    feed.url(),
                    feed.category(),
                    feedPolicy.eligibility(),
                    feedPolicy.policyRationale()
            ));

            if (request.autoRegister() && !sourceRepository.existsByPublisherIdAndSourceUrl(publisher.getId(), feed.url())) {
                sourceEntity.setEligibilityStatus(feedPolicy.eligibility());
                publisher.addSource(sourceEntity);
            }
        }

        publisher.setEligibilityStatus(domainPolicy.eligibility());
        publisher.setRobotsStatus(domainPolicy.robotsStatus());

        if (request.autoRegister()) {
            PublisherEntity saved = publisherRepository.save(publisher);
            policyEngine.recordPolicyCheck(saved, null, domainPolicy);
            return new DiscoverPublisherRequest.DiscoveryResult(
                    saved.getId(),
                    saved.getCanonicalDomain(),
                    saved.getWebsiteUrl(),
                    saved.getName(),
                    saved.getEligibilityStatus(),
                    domainPolicy.policyRationale(),
                    sourceItems,
                    true
            );
        }

        return new DiscoverPublisherRequest.DiscoveryResult(
                publisher.getId(),
                domain,
                websiteUrl,
                name,
                domainPolicy.eligibility(),
                domainPolicy.policyRationale(),
                sourceItems,
                false
        );
    }

    /**
     * Re-evaluates policy and health for a publisher and all its sources.
     */
    @Transactional
    public PublisherDto recheckPublisher(UUID publisherId) {
        PublisherEntity publisher = publisherRepository.findById(publisherId)
                .orElseThrow(() -> new ResourceNotFoundException("Publisher not found with id: " + publisherId));

        // Re-assess domain policy
        SourcePolicyEngine.PolicyAssessmentResult domainPolicy = policyEngine.assessPolicy(publisher, null);
        policyEngine.recordPolicyCheck(publisher, null, domainPolicy);

        List<PublisherSourceEntity> sources = sourceRepository.findByPublisherId(publisherId);
        HealthStatus worstHealth = HealthStatus.HEALTHY;

        for (PublisherSourceEntity src : sources) {
            // Re-assess source policy
            SourcePolicyEngine.PolicyAssessmentResult srcPolicy = policyEngine.assessPolicy(publisher, src);
            policyEngine.recordPolicyCheck(publisher, src, srcPolicy);

            // Health check
            SourceHealthMonitor.SourceCheckResult healthResult = healthMonitor.checkSourceHealth(publisher, src);
            if (healthResult.healthStatus().ordinal() > worstHealth.ordinal()) {
                worstHealth = healthResult.healthStatus();
            }
        }

        if (!sources.isEmpty()) {
            publisher.setHealthStatus(worstHealth);
        }

        PublisherEntity updated = publisherRepository.save(publisher);
        return PublisherDto.fromEntity(updated);
    }

    /**
     * Administratively disables a publisher and all associated sources.
     */
    @Transactional
    public PublisherDto disablePublisher(UUID publisherId) {
        PublisherEntity publisher = publisherRepository.findById(publisherId)
                .orElseThrow(() -> new ResourceNotFoundException("Publisher not found with id: " + publisherId));

        publisher.setActive(false);
        publisher.setEligibilityStatus(PolicyEligibility.DISABLED);

        List<PublisherSourceEntity> sources = sourceRepository.findByPublisherId(publisherId);
        for (PublisherSourceEntity src : sources) {
            src.setActive(false);
            src.setEligibilityStatus(PolicyEligibility.DISABLED);
        }

        PublisherEntity updated = publisherRepository.save(publisher);
        log.info("Publisher {} ({}) disabled administratively.", publisher.getName(), publisher.getCanonicalDomain());
        return PublisherDto.fromEntity(updated);
    }

    private Sort createSort(String sortBy, String sortDir) {
        String prop = switch (sortBy != null ? sortBy.toLowerCase(Locale.ROOT) : "") {
            case "name" -> "name";
            case "domain" -> "canonicalDomain";
            case "country" -> "countryCode";
            case "eligibility" -> "eligibilityStatus";
            case "health" -> "healthStatus";
            default -> "createdAt";
        };
        Sort.Direction dir = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(dir, prop);
    }

    private String capitalizeDomain(String domain) {
        if (domain == null || domain.isBlank()) return "Unknown Publisher";
        String[] parts = domain.split("\\.");
        if (parts.length > 0) {
            String name = parts[0];
            return Character.toUpperCase(name.charAt(0)) + name.substring(1);
        }
        return domain;
    }
}
