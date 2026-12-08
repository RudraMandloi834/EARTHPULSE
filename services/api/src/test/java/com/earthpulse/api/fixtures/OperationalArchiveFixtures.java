package com.earthpulse.api.fixtures;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;

import java.time.Duration;
import java.time.Instant;

/**
 * Deterministic, clearly-marked fixture dataset for historical-archive and first-party-feed
 * integration tests.
 * <p>
 * The production pipeline never fabricates news. This fixture only exists under
 * {@code src/test/java} and is inserted inside the test-managed transaction, so every row is
 * rolled back once the test completes. It exists because CI starts from an empty PostGIS
 * database, whereas the archive/feed integration tests previously depended on a developer's
 * locally pre-populated archive.
 * <p>
 * The seeded shape deliberately covers every dimension the tests assert on:
 * <ul>
 *     <li>180 processed + 180 collected articles (the archive stats lower bound)</li>
 *     <li>India ({@code IN}) articles with verified coordinates inside the spatial query area</li>
 *     <li>United Kingdom ({@code GB}) {@code POLITICS_GOVERNMENT} articles</li>
 *     <li>{@code TECHNOLOGY_AI} articles</li>
 *     <li>titles containing "Cabinet" for the keyword-search assertion</li>
 * </ul>
 */
public final class OperationalArchiveFixtures {

    /** Total processed + collected rows seeded by {@link #seed}. */
    public static final int TOTAL_ARTICLES = 180;

    private static final int INDIA_ARTICLES = 90;
    private static final int UK_ARTICLES = 45;
    private static final int TECH_ARTICLES = 45;

    private static final String FIXTURE_DOMAIN_SUFFIX = "fixtures.earthpulse.local";

    private OperationalArchiveFixtures() {
    }

    /**
     * Seeds the fixture dataset using the supplied repositories. Call within a
     * {@code @Transactional} test so all inserts roll back.
     */
    public static void seed(
            PublisherRepository publisherRepository,
            PublisherSourceRepository sourceRepository,
            CollectedArticleRepository collectedArticleRepository,
            ProcessedArticleRepository processedArticleRepository
    ) {
        Instant now = Instant.now();

        Tenant india = ensureTenant(
                publisherRepository, sourceRepository,
                "EarthPulse Fixture India", "fixtures-india." + FIXTURE_DOMAIN_SUFFIX,
                "India", "IN", PublisherType.NATIONAL_NEWSPAPER, "Politics, India"
        );
        Tenant uk = ensureTenant(
                publisherRepository, sourceRepository,
                "EarthPulse Fixture UK", "fixtures-uk." + FIXTURE_DOMAIN_SUFFIX,
                "United Kingdom", "GB", PublisherType.NATIONAL_NEWSPAPER, "Politics, World"
        );
        Tenant tech = ensureTenant(
                publisherRepository, sourceRepository,
                "EarthPulse Fixture Tech", "fixtures-tech." + FIXTURE_DOMAIN_SUFFIX,
                "United States", "US", PublisherType.SCIENCE_TECH, "Technology, AI"
        );

        seedGroup(
                collectedArticleRepository, processedArticleRepository, india,
                0, INDIA_ARTICLES, "India", "IN", "POLITICS_GOVERNMENT",
                "Cabinet approves national infrastructure package", true, now
        );
        seedGroup(
                collectedArticleRepository, processedArticleRepository, uk,
                INDIA_ARTICLES, UK_ARTICLES, "United Kingdom", "GB", "POLITICS_GOVERNMENT",
                "Parliament debates public policy reform", false, now
        );
        seedGroup(
                collectedArticleRepository, processedArticleRepository, tech,
                INDIA_ARTICLES + UK_ARTICLES, TECH_ARTICLES, "United States", "US", "TECHNOLOGY_AI",
                "AI research model advances benchmark performance", false, now
        );

        collectedArticleRepository.flush();
        processedArticleRepository.flush();
    }

    private record Tenant(PublisherEntity publisher, PublisherSourceEntity source) {
    }

    private static Tenant ensureTenant(
            PublisherRepository publisherRepository,
            PublisherSourceRepository sourceRepository,
            String name,
            String domain,
            String country,
            String countryCode,
            PublisherType publisherType,
            String topicCategories
    ) {
        PublisherEntity publisher = publisherRepository.findByCanonicalDomain(domain)
                .orElseGet(() -> {
                    PublisherEntity created = new PublisherEntity(
                            name, domain, "https://" + domain,
                            country, countryCode, "National", "en",
                            publisherType, CoverageScope.NATIONAL, topicCategories
                    );
                    created.setTrustScore(0.90);
                    created.setActive(true);
                    created.setEligibilityStatus(PolicyEligibility.ALLOWED);
                    created.setHealthStatus(HealthStatus.HEALTHY);
                    created.setRobotsStatus("ALLOWED");
                    return publisherRepository.save(created);
                });

        String feedUrl = "https://" + domain + "/feed.xml";
        PublisherSourceEntity source = sourceRepository
                .findByPublisherIdAndSourceUrl(publisher.getId(), feedUrl)
                .orElseGet(() -> {
                    PublisherSourceEntity created = new PublisherSourceEntity(
                            publisher, name + " RSS", AccessMethod.RSS, feedUrl, topicCategories
                    );
                    created.setActive(true);
                    created.setEligibilityStatus(PolicyEligibility.ALLOWED);
                    created.setHealthStatus(HealthStatus.HEALTHY);
                    return sourceRepository.save(created);
                });

        return new Tenant(publisher, source);
    }

    private static void seedGroup(
            CollectedArticleRepository collectedArticleRepository,
            ProcessedArticleRepository processedArticleRepository,
            Tenant tenant,
            int startIndex,
            int count,
            String country,
            String countryCode,
            String primaryCategory,
            String titlePrefix,
            boolean withIndiaCoordinates,
            Instant now
    ) {
        for (int offset = 0; offset < count; offset++) {
            int index = startIndex + offset;
            // 1-5 days old: comfortably inside the feed test's 30d window.
            Instant publishedAt = now
                    .minus(Duration.ofDays((offset % 5) + 1))
                    .minus(Duration.ofMinutes(offset));
            String canonicalUrl = "https://" + tenant.publisher().getCanonicalDomain() + "/articles/" + index;
            String normalizedUrlHash = String.format("%064d", index + 1);
            String title = titlePrefix + " " + index;
            String summary = title + ". Deterministic fixture record for integration verification.";

            CollectedArticleEntity collected = new CollectedArticleEntity(
                    tenant.publisher().getId(),
                    tenant.source().getId(),
                    canonicalUrl,
                    normalizedUrlHash,
                    title,
                    summary,
                    "EarthPulse Fixture Desk",
                    publishedAt,
                    null,
                    "en",
                    null
            );
            collected.setProcessingStatus("PROCESSED");
            collected.setProcessedAt(publishedAt);
            collectedArticleRepository.save(collected);

            ProcessedArticleEntity processed = new ProcessedArticleEntity();
            processed.setCollectedArticleId(collected.getId());
            processed.setPublisherId(tenant.publisher().getId());
            processed.setSourceId(tenant.source().getId());
            // Populate the read-only associations in memory as well. The IDs above drive the
            // INSERT, but the archive service reads publisher/source/collected provenance from
            // these lazy associations, and the fixture rows are already in the persistence
            // context so Hibernate would not lazily re-load them.
            processed.setPublisher(tenant.publisher());
            processed.setSource(tenant.source());
            processed.setCollectedArticle(collected);

            processed.setCanonicalUrl(canonicalUrl);
            processed.setTitle(title);
            processed.setSummary(summary);
            processed.setAuthor("EarthPulse Fixture Desk");
            processed.setNormalizedPublishedAt(publishedAt);
            processed.setPublishedAtConfidence("EXACT");
            processed.setPublishedAtSource("PROVIDER_TIMESTAMP");
            processed.setLanguage("en");
            processed.setLanguageConfidence(1.0);
            processed.setEnglish(true);
            processed.setPrimaryCategory(primaryCategory);
            processed.setPrimaryCategoryConfidence(0.95);
            processed.setMatchedCategories("[]");
            processed.setCountry(country);
            processed.setCountryCode(countryCode);
            if (withIndiaCoordinates) {
                processed.setStateProvince("Maharashtra");
                processed.setCity("Mumbai");
                processed.setRegion("West India");
                processed.setLatitude(19.0760 + (offset % 5) * 0.01);
                processed.setLongitude(72.8777 + (offset % 5) * 0.01);
                processed.setGeographicConfidence(0.95);
                processed.setGeographicScope("NATIONAL");
            } else {
                processed.setGeographicConfidence(0.0);
                processed.setGeographicScope("UNCERTAIN");
            }
            processed.setGeographicMatchedSignals("[]");
            processed.setExactDuplicate(false);
            processed.setSyndicated(false);
            processed.setSyndicatedSourceCount(1);
            processed.setProcessingStatus("PROCESSED");
            processed.setProcessingVersion("test-fixtures-1.0.0");
            processed.setProcessedAt(publishedAt);
            processed.setMissingMetadataFlags("[]");
            processed.updateLocationFromCoordinates();
            processedArticleRepository.save(processed);
        }
    }
}
