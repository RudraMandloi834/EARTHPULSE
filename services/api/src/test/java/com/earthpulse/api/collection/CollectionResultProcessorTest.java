package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.CollectedArticleDto;
import com.earthpulse.api.collection.dto.RawFeedItem;
import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.service.ArticleIdentityEngine;
import com.earthpulse.api.collection.service.CollectionResultProcessor;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.PublisherType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CollectionResultProcessorTest {

    private ArticleIdentityEngine identityEngine;
    private CollectedArticleRepository articleRepository;
    private ObjectMapper objectMapper;
    private CollectionResultProcessor processor;

    @BeforeEach
    void setUp() {
        identityEngine = new ArticleIdentityEngine();
        articleRepository = mock(CollectedArticleRepository.class);
        objectMapper = new ObjectMapper();
        processor = new CollectionResultProcessor(identityEngine, articleRepository, objectMapper);
    }

    @Test
    @DisplayName("Should persist new articles and detect duplicates via batch normalized URL hash lookup")
    void testProcessAndPersistDeduplication() {
        PublisherEntity publisher = new PublisherEntity("The Hindu", "thehindu.com", PublisherType.NATIONAL_NEWSPAPER);
        publisher.setId(UUID.randomUUID());

        PublisherSourceEntity source = new PublisherSourceEntity(publisher.getId(), "https://thehindu.com/rss", AccessMethod.RSS);
        source.setId(UUID.randomUUID());

        RawFeedItem item1 = new RawFeedItem("https://thehindu.com/news/1?utm_source=rss", "Article 1", "Desc 1", "Author 1", Instant.now(), null, null, null, null);
        RawFeedItem item2 = new RawFeedItem("https://thehindu.com/news/2", "Article 2", "Desc 2", "Author 2", Instant.now(), null, null, null, null);

        // Assume item1 already exists in DB
        String hash1 = identityEngine.computeIdentity(item1.rawUrl(), item1.title(), publisher.getCanonicalDomain()).normalizedUrlHash();

        when(articleRepository.findExistingUrlHashes(eq(source.getId()), anyCollection())).thenReturn(Set.of(hash1));
        when(articleRepository.saveAll(anyCollection())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<CollectedArticleEntity> batch = List.copyOf(invocation.getArgument(0));
            batch.forEach(e -> e.setId(UUID.randomUUID()));
            return batch;
        });

        CollectionResultProcessor.ProcessingResult result = processor.processAndPersist(publisher, source, List.of(item1, item2));

        assertThat(result.discoveredCount()).isEqualTo(2);
        assertThat(result.duplicateCount()).isEqualTo(1);
        assertThat(result.acceptedCount()).isEqualTo(1);
        assertThat(result.savedArticles()).hasSize(1);
        assertThat(result.savedArticles().get(0).title()).isEqualTo("Article 2");
        verify(articleRepository, times(1)).findExistingUrlHashes(eq(source.getId()), anyCollection());
        verify(articleRepository, times(1)).saveAll(anyCollection());
    }

    @Test
    @DisplayName("Should persist each article once across repeated collector runs of the same feed")
    void testRepeatedCollectorRunsDoNotDuplicateArticles() {
        PublisherEntity publisher = new PublisherEntity("The Hindu", "thehindu.com", PublisherType.NATIONAL_NEWSPAPER);
        publisher.setId(UUID.randomUUID());

        PublisherSourceEntity source = new PublisherSourceEntity(publisher.getId(), "https://thehindu.com/rss", AccessMethod.RSS);
        source.setId(UUID.randomUUID());

        RawFeedItem item1 = new RawFeedItem("https://thehindu.com/news/1?utm_source=rss", "Article 1", "Desc 1", null, Instant.now(), null, null, null, null);
        RawFeedItem item2 = new RawFeedItem("https://thehindu.com/news/2", "Article 2", "Desc 2", null, Instant.now(), null, null, null, null);
        String hash1 = identityEngine.computeIdentity(item1.rawUrl(), item1.title(), publisher.getCanonicalDomain()).normalizedUrlHash();
        String hash2 = identityEngine.computeIdentity(item2.rawUrl(), item2.title(), publisher.getCanonicalDomain()).normalizedUrlHash();

        // First run: neither hash exists. Second run: both hashes already persisted.
        when(articleRepository.findExistingUrlHashes(eq(source.getId()), anyCollection()))
                .thenReturn(Set.of(), Set.of(hash1, hash2));
        when(articleRepository.saveAll(anyCollection())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<CollectedArticleEntity> batch = List.copyOf(invocation.getArgument(0));
            batch.forEach(e -> e.setId(UUID.randomUUID()));
            return batch;
        });

        CollectionResultProcessor.ProcessingResult first =
                processor.processAndPersist(publisher, source, List.of(item1, item2));
        CollectionResultProcessor.ProcessingResult second =
                processor.processAndPersist(publisher, source, List.of(item1, item2));

        assertThat(first.acceptedCount()).isEqualTo(2);
        assertThat(first.duplicateCount()).isZero();
        assertThat(second.acceptedCount()).isZero();
        assertThat(second.duplicateCount()).isEqualTo(2);
        verify(articleRepository, times(1)).saveAll(anyCollection());
    }

    @Test
    @DisplayName("Should accurately convert CollectedArticleDto to NewsArticleDto contract")
    void testToNewsArticleDtoHandoff() {
        PublisherEntity publisher = new PublisherEntity("The Hindu", "thehindu.com", PublisherType.NATIONAL_NEWSPAPER);
        publisher.setCountry("India");
        publisher.setTopicCategories("Politics, Economy, Disasters");

        CollectedArticleDto dto = new CollectedArticleDto(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "https://thehindu.com/news/cyclone-alert",
                "sha256hash",
                "Cyclone Alert for Andhra Coast",
                "Severe winds expected.",
                "Weather Bureau",
                Instant.parse("2026-11-11T00:00:00Z"),
                Instant.parse("2026-11-11T01:00:00Z"),
                "fingerprint",
                "en",
                null
        );

        NewsArticleDto newsDto = processor.toNewsArticleDto(dto, publisher);

        assertThat(newsDto.id()).isEqualTo(dto.id().toString());
        assertThat(newsDto.title()).isEqualTo("Cyclone Alert for Andhra Coast");
        assertThat(newsDto.url()).isEqualTo("https://thehindu.com/news/cyclone-alert");
        assertThat(newsDto.domain()).isEqualTo("thehindu.com");
        assertThat(newsDto.sourceCountry()).isEqualTo("India");
        assertThat(newsDto.topic()).isEqualTo("Politics, Economy, Disasters");
        assertThat(newsDto.provider()).isEqualTo("earthpulse-independent");
        assertThat(newsDto.publishedAt()).isEqualTo(Instant.parse("2026-11-11T00:00:00Z"));
    }
}
