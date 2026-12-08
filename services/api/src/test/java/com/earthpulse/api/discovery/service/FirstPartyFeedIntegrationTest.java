package com.earthpulse.api.discovery.service;

import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.discovery.dto.FirstPartyFeedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.fixtures.OperationalArchiveFixtures;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class FirstPartyFeedIntegrationTest {

    @Autowired
    private FirstPartyFeedService firstPartyFeedService;

    @Autowired
    private PersonalizedDiscoveryService personalizedDiscoveryService;

    @Autowired
    private PublisherRepository publisherRepository;

    @Autowired
    private PublisherSourceRepository publisherSourceRepository;

    @Autowired
    private CollectedArticleRepository collectedArticleRepository;

    @Autowired
    private ProcessedArticleRepository processedArticleRepository;

    @BeforeEach
    void seedDeterministicFirstPartyFeed() {
        // CI starts from an empty PostGIS database. Seed a clearly-marked fixture dataset inside
        // this test's transaction so the feed assertions do not depend on developer-local data.
        OperationalArchiveFixtures.seed(
                publisherRepository,
                publisherSourceRepository,
                collectedArticleRepository,
                processedArticleRepository
        );
        // The discovery candidate pool is a process-wide cache; evict it so the freshly seeded
        // rows are read from the current transaction instead of a stale cached pool.
        personalizedDiscoveryService.invalidateCache();
    }

    @AfterEach
    void clearProcessWideCaches() {
        // The fixture rows are rolled back with the test transaction; drop any candidate/status
        // snapshots derived from them so later tests never observe rolled-back articles.
        personalizedDiscoveryService.invalidateCache();
        firstPartyFeedService.invalidateCache();
    }

    @Test
    @DisplayName("Specification pushdown filters PostgreSQL articles cleanly by country, category, timeRange, and search query")
    void shouldFilterPostgreSqlFeedAcrossDimensionsWithoutSqlTypeErrors() {
        FirstPartyFeedResponse gbPolitics = firstPartyFeedService.getFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "GB", null, null, "POLITICS_GOVERNMENT", null, "30d", null, null, null,
                "ranked", "topics", false, true, null, null, 0, 20
        ));
        assertThat(gbPolitics.status()).isEqualTo("OK");
        assertThat(gbPolitics.items()).isNotEmpty();
        assertThat(gbPolitics.items()).allSatisfy(item -> {
            assertThat(item.countryCode()).isEqualTo("GB");
            assertThat(item.primaryCategory()).isEqualTo("POLITICS_GOVERNMENT");
        });

        FirstPartyFeedResponse techFeed = firstPartyFeedService.getFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                null, null, null, "TECHNOLOGY_AI", null, "30d", null, null, null,
                "ranked", "topics", false, true, null, null, 0, 20
        ));
        assertThat(techFeed.status()).isEqualTo("OK");
        assertThat(techFeed.items()).isNotEmpty();
        assertThat(techFeed.items())
                .extracting(PersonalizedArticleDto::primaryCategory)
                .containsOnly("TECHNOLOGY_AI");

        FirstPartyFeedResponse searchFeed = firstPartyFeedService.getFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "IN", null, null, null, "cabinet", "30d", null, null, null,
                "latest", "latest", false, true, null, null, 0, 20
        ));
        assertThat(searchFeed.status()).isIn("OK", "NO_MATCHES");
        if ("OK".equals(searchFeed.status())) {
            assertThat(searchFeed.items()).allSatisfy(item -> assertThat(item.countryCode()).isEqualTo("IN"));
        }
    }
}
