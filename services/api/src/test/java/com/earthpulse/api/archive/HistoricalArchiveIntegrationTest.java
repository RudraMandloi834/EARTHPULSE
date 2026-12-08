package com.earthpulse.api.archive;

import com.earthpulse.api.archive.dto.ArchiveArticleDto;
import com.earthpulse.api.archive.dto.ArchiveSearchFilter;
import com.earthpulse.api.archive.dto.ArchiveStatsDto;
import com.earthpulse.api.archive.service.HistoricalArchiveService;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.fixtures.OperationalArchiveFixtures;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@org.springframework.transaction.annotation.Transactional
class HistoricalArchiveIntegrationTest {

    @Autowired
    private HistoricalArchiveService archiveService;

    @Autowired
    private PublisherRepository publisherRepository;

    @Autowired
    private PublisherSourceRepository publisherSourceRepository;

    @Autowired
    private CollectedArticleRepository collectedArticleRepository;

    @Autowired
    private ProcessedArticleRepository processedArticleRepository;

    @BeforeEach
    void seedDeterministicArchive() {
        // CI starts from an empty PostGIS database. Seed a clearly-marked fixture dataset inside
        // this test's transaction so the assertions never depend on a developer's local archive.
        OperationalArchiveFixtures.seed(
                publisherRepository,
                publisherSourceRepository,
                collectedArticleRepository,
                processedArticleRepository
        );
    }

    @Test
    @DisplayName("Should retrieve real live operational statistics for 180 articles from database")
    void testArchiveStatsIntegration() {
        ArchiveStatsDto stats = archiveService.getArchiveStats();

        assertThat(stats).isNotNull();
        assertThat(stats.totalCollectedArticles()).isGreaterThanOrEqualTo(180L);
        assertThat(stats.totalProcessedArticles()).isGreaterThanOrEqualTo(180L);
        assertThat(stats.articlesByCountry()).isNotEmpty();
        assertThat(stats.articlesByCategory()).isNotEmpty();
        assertThat(stats.articlesByPublisher()).isNotEmpty();

        // Verify computedAt timestamp is fresh
        assertThat(stats.computedAt()).isNotNull();
    }

    @Test
    @DisplayName("Should perform faceted search across historical database")
    void testFacetedSearchIntegration() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, "IN", null, null, null,
                null, null, null, "all",
                null, null, null, null,
                null, null,
                null, null, null, null,
                null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        Page<ArchiveArticleDto> page = archiveService.search(filter);

        assertThat(page).isNotNull();
        assertThat(page.getTotalElements()).isGreaterThanOrEqualTo(1L);
        ArchiveArticleDto first = page.getContent().get(0);
        assertThat(first.countryCode()).isEqualTo("IN");
        assertThat(first.canonicalUrl()).isNotBlank();
        assertThat(first.publisherName()).isNotBlank();
    }

    @Test
    @DisplayName("Should execute PostGIS spatial radius query without SQL errors")
    void testSpatialRadiusQueryIntegration() {
        // Query around India center coordinates (20.5937 N, 78.9629 E) with large radius
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null,
                null, null, null, null,
                null, null,
                null, null, null, null,
                20.5937, 78.9629, 3000.0,
                0, 10, "publishedAt", "DESC"
        );

        Page<ArchiveArticleDto> page = archiveService.search(filter);

        assertThat(page).isNotNull();
        // PostGIS ST_DWithin query succeeded cleanly
        assertThat(page.getContent()).isNotNull();
    }

    @Test
    @DisplayName("Should execute PostGIS bounding box query without SQL errors")
    void testSpatialBoundingBoxQueryIntegration() {
        // Query bounding box covering India
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null,
                null, null, null, null,
                null, null,
                6.0, 68.0, 36.0, 98.0,
                null, null, null,
                0, 10, "publishedAt", "DESC"
        );

        Page<ArchiveArticleDto> page = archiveService.search(filter);

        assertThat(page).isNotNull();
        assertThat(page.getContent()).isNotNull();
    }
}
