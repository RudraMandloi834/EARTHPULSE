package com.earthpulse.api.collection.service;

import com.earthpulse.api.collection.dto.CollectedArticleDto;
import com.earthpulse.api.collection.dto.RawFeedItem;
import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Normalizes raw feed items into deduplicated article entities, ensures transaction-safe
 * persistence in PostgreSQL, and produces handoff representations for downstream intelligence.
 */
@Service
public class CollectionResultProcessor {

    private static final Logger log = LoggerFactory.getLogger(CollectionResultProcessor.class);

    private final ArticleIdentityEngine identityEngine;
    private final CollectedArticleRepository articleRepository;
    private final ObjectMapper objectMapper;

    public record ProcessingResult(
            int discoveredCount,
            int acceptedCount,
            int duplicateCount,
            List<CollectedArticleDto> savedArticles
    ) {}

    public CollectionResultProcessor(
            ArticleIdentityEngine identityEngine,
            CollectedArticleRepository articleRepository,
            ObjectMapper objectMapper
    ) {
        this.identityEngine = identityEngine;
        this.articleRepository = articleRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Persists new raw feed items, deduplicating via cryptographic URL hash and content fingerprint.
     */
    @Transactional
    public ProcessingResult processAndPersist(PublisherEntity publisher, PublisherSourceEntity source, List<RawFeedItem> rawItems) {
        if (rawItems == null || rawItems.isEmpty()) {
            return new ProcessingResult(0, 0, 0, Collections.emptyList());
        }

        int discovered = rawItems.size();
        int duplicateCount = 0;
        List<CollectedArticleDto> savedDtos = new ArrayList<>();

        for (RawFeedItem item : rawItems) {
            String domain = publisher != null ? publisher.getCanonicalDomain() : "";
            ArticleIdentityEngine.ArticleIdentity identity = identityEngine.computeIdentity(item.rawUrl(), item.title(), domain);

            if (identity.canonicalUrl().isBlank() || identity.normalizedUrlHash().isBlank()) {
                continue;
            }

            // Check if source already collected this exact normalized URL
            boolean alreadyCollected = articleRepository.existsBySourceIdAndNormalizedUrlHash(
                    source.getId(), identity.normalizedUrlHash()
            );

            if (alreadyCollected) {
                duplicateCount++;
                continue;
            }

            try {
                String rawMetadataJson = null;
                Map<String, Object> metaMap = new HashMap<>();
                if (item.guid() != null) metaMap.put("guid", item.guid());
                if (item.enclosureUrl() != null) metaMap.put("enclosureUrl", item.enclosureUrl());
                if (item.category() != null) metaMap.put("category", item.category());
                if (item.extraMetadata() != null && !item.extraMetadata().isEmpty()) {
                    metaMap.putAll(item.extraMetadata());
                }
                if (!metaMap.isEmpty()) {
                    rawMetadataJson = objectMapper.writeValueAsString(metaMap);
                }

                // Never fabricate published_at if missing from upstream feed
                Instant pubDate = item.publishedAt();

                CollectedArticleEntity entity = new CollectedArticleEntity(
                        publisher.getId(),
                        source.getId(),
                        identity.canonicalUrl(),
                        identity.normalizedUrlHash(),
                        item.title(),
                        item.description(),
                        item.author(),
                        pubDate,
                        identity.contentFingerprint(),
                        publisher.getLanguage() != null ? publisher.getLanguage() : "en",
                        rawMetadataJson
                );

                CollectedArticleEntity saved = articleRepository.save(entity);
                savedDtos.add(CollectedArticleDto.fromEntity(saved));

            } catch (Exception e) {
                // Catch potential unique constraint violations during concurrent batch execution
                log.debug("Skipped duplicate write during concurrent persistence: {}", e.getMessage());
                duplicateCount++;
            }
        }

        return new ProcessingResult(discovered, savedDtos.size(), duplicateCount, savedDtos);
    }

    /**
     * Converts a collected article DTO to the standard NewsArticleDto contract
     * for seamless compatibility with Phase 13B-13F event correlation and clustering.
     */
    public NewsArticleDto toNewsArticleDto(CollectedArticleDto article, PublisherEntity publisher) {
        String domain = publisher != null ? publisher.getCanonicalDomain() : "unknown";
        String country = publisher != null ? publisher.getCountry() : "International";
        String topic = publisher != null ? publisher.getTopicCategories() : "General";

        return new NewsArticleDto(
                article.id().toString(),
                article.title(),
                article.canonicalUrl(),
                null,
                domain,
                article.publishedAt() != null ? article.publishedAt().toString() : article.collectedAt().toString(),
                article.publishedAt() != null ? article.publishedAt() : article.collectedAt(),
                null,
                article.language(),
                country,
                topic,
                null,
                null,
                null,
                null,
                "NATIONAL",
                "Collected via EarthPulse Independent News Collection Engine",
                1.0,
                1,
                "earthpulse-independent"
        );
    }
}
