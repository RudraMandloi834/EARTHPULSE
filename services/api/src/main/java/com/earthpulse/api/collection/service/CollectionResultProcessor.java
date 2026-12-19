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
     * Persists new raw feed items using single-query batch URL-hash deduplication
     * and batched entity persistence to minimize WAN database roundtrips.
     */
    @Transactional
    public ProcessingResult processAndPersist(PublisherEntity publisher, PublisherSourceEntity source, List<RawFeedItem> rawItems) {
        if (rawItems == null || rawItems.isEmpty()) {
            return new ProcessingResult(0, 0, 0, Collections.emptyList());
        }

        long startNs = System.nanoTime();
        int discovered = rawItems.size();
        int duplicateCount = 0;
        String domain = publisher != null ? publisher.getCanonicalDomain() : "";
        String defaultLanguage = (publisher != null && publisher.getLanguage() != null) ? publisher.getLanguage() : "en";

        // Step 1: Compute canonical identities and skip intra-feed duplicate hashes
        record CandidateEntry(RawFeedItem item, ArticleIdentityEngine.ArticleIdentity identity) {}
        List<CandidateEntry> uniqueCandidates = new ArrayList<>(rawItems.size());
        Set<String> seenInFeed = new HashSet<>();
        List<String> candidateHashes = new ArrayList<>(rawItems.size());

        for (RawFeedItem item : rawItems) {
            ArticleIdentityEngine.ArticleIdentity identity =
                    identityEngine.computeIdentity(item.rawUrl(), item.title(), domain);
            if (identity.canonicalUrl().isBlank() || identity.normalizedUrlHash().isBlank()) {
                continue;
            }
            if (!seenInFeed.add(identity.normalizedUrlHash())) {
                duplicateCount++;
                continue;
            }
            uniqueCandidates.add(new CandidateEntry(item, identity));
            candidateHashes.add(identity.normalizedUrlHash());
        }

        if (uniqueCandidates.isEmpty()) {
            return new ProcessingResult(discovered, 0, duplicateCount, Collections.emptyList());
        }

        // Step 2: Batch-fetch already collected URL hashes in 1 query for this source
        Set<String> existingHashes = source.getId() != null
                ? articleRepository.findExistingUrlHashes(source.getId(), candidateHashes)
                : Collections.emptySet();
        if (existingHashes == null) {
            existingHashes = Collections.emptySet();
        }

        List<CollectedArticleEntity> toPersist = new ArrayList<>();
        for (CandidateEntry entry : uniqueCandidates) {
            if (existingHashes.contains(entry.identity().normalizedUrlHash())) {
                duplicateCount++;
                continue;
            }

            RawFeedItem item = entry.item();
            ArticleIdentityEngine.ArticleIdentity identity = entry.identity();
            String rawMetadataJson = serializeMetadata(item, source);

            CollectedArticleEntity entity = new CollectedArticleEntity(
                    publisher.getId(),
                    source.getId(),
                    identity.canonicalUrl(),
                    identity.normalizedUrlHash(),
                    item.title(),
                    item.description(),
                    item.author(),
                    item.publishedAt(), // Never fabricate published_at
                    identity.contentFingerprint(),
                    defaultLanguage,
                    rawMetadataJson
            );
            toPersist.add(entity);
        }

        List<CollectedArticleDto> savedDtos = new ArrayList<>(toPersist.size());
        if (!toPersist.isEmpty()) {
            try {
                List<CollectedArticleEntity> savedBatch = articleRepository.saveAll(toPersist);
                for (CollectedArticleEntity saved : savedBatch) {
                    savedDtos.add(CollectedArticleDto.fromEntity(saved));
                }
            } catch (Exception batchEx) {
                // Fall back to individual save isolation if a concurrent writer inserted a duplicate
                log.debug("Batch collection write fell back to item isolation: {}", batchEx.getMessage());
                for (CollectedArticleEntity entity : toPersist) {
                    try {
                        CollectedArticleEntity saved = articleRepository.save(entity);
                        savedDtos.add(CollectedArticleDto.fromEntity(saved));
                    } catch (Exception e) {
                        log.debug("Skipped duplicate write during concurrent persistence: {}", e.getMessage());
                        duplicateCount++;
                    }
                }
            }
        }

        long dbMs = (System.nanoTime() - startNs) / 1_000_000L;
        if (!toPersist.isEmpty()) {
            log.debug("Persisted source {} batch: discovered={}, accepted={}, duplicates={}, dbMs={}",
                    source.getId(), discovered, savedDtos.size(), duplicateCount, dbMs);
        }

        return new ProcessingResult(discovered, savedDtos.size(), duplicateCount, savedDtos);
    }

    private String serializeMetadata(RawFeedItem item, PublisherSourceEntity source) {
        try {
            Map<String, Object> metaMap = new HashMap<>();
            if (item.guid() != null) metaMap.put("guid", item.guid());
            if (item.enclosureUrl() != null) metaMap.put("enclosureUrl", item.enclosureUrl());
            if (item.category() != null) metaMap.put("category", item.category());
            if (source != null && source.getCategory() != null && !source.getCategory().isBlank()) {
                // Preserve the curated publisher section (for example "Sports") so the
                // processing classifier can use it as a feed hint after collection.
                metaMap.put("sourceCategory", source.getCategory().trim());
            }
            if (item.extraMetadata() != null && !item.extraMetadata().isEmpty()) {
                metaMap.putAll(item.extraMetadata());
            }
            return metaMap.isEmpty() ? null : objectMapper.writeValueAsString(metaMap);
        } catch (Exception e) {
            return null;
        }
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
