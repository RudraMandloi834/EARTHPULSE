package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.service.ArticleIdentityEngine;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.DuplicateAnalysisDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Stage E: Canonicalization, Exact Duplicate & Wire Syndication Intelligence Engine.
 * Detects identical stories syndicated across disparate news outlets using deterministic
 * token Jaccard similarity while preserving independent publisher attribution and source URLs.
 */
@Component
public class DuplicateSyndicationStage {

    private final ProcessingProperties properties;
    private final ArticleIdentityEngine identityEngine;
    private final ProcessedArticleRepository processedRepository;

    private static final Set<String> STOPWORDS = Set.of(
            "the", "a", "an", "and", "or", "but", "in", "on", "at", "to", "for", "of", "with",
            "by", "from", "up", "about", "into", "over", "after", "is", "was", "are", "were",
            "says", "said", "has", "have", "had", "will", "would", "could", "should", "not"
    );

    public DuplicateSyndicationStage(
            ProcessingProperties properties,
            ArticleIdentityEngine identityEngine,
            ProcessedArticleRepository processedRepository
    ) {
        this.properties = properties;
        this.identityEngine = identityEngine;
        this.processedRepository = processedRepository;
    }

    private static final int SYNDICATION_BATCH_LIMIT = 1000;

    /**
     * Mutable per-batch cache of recent pre-tokenized syndication candidates
     * so a 200-article processing batch performs 1 lightweight SQL projection
     * query instead of 200 unbounded full-entity table scans.
     */
    public static final class SyndicationBatchContext {
        private final List<SyndicationCandidate> candidates;

        SyndicationBatchContext(List<SyndicationCandidate> candidates) {
            this.candidates = candidates;
        }

        public static SyndicationBatchContext empty() {
            return new SyndicationBatchContext(new ArrayList<>());
        }

        public int size() {
            return candidates.size();
        }

        public void registerProcessed(UUID id, String title, String clusterId, int sourceCount, Set<String> tokens) {
            if (id != null && tokens != null && !tokens.isEmpty()) {
                candidates.add(new SyndicationCandidate(id, title, clusterId, sourceCount, tokens));
            }
        }
    }

    static final class SyndicationCandidate {
        final UUID id;
        final String title;
        String clusterId;
        int sourceCount;
        final Set<String> tokens;

        SyndicationCandidate(UUID id, String title, String clusterId, int sourceCount, Set<String> tokens) {
            this.id = id;
            this.title = title;
            this.clusterId = clusterId;
            this.sourceCount = Math.max(1, sourceCount);
            this.tokens = tokens;
        }
    }

    /**
     * Preloads and tokenizes recent syndication candidates once per processing batch.
     */
    public SyndicationBatchContext loadBatchContext(Instant referenceTime) {
        Instant cutoff = (referenceTime != null ? referenceTime : Instant.now())
                .minus(Duration.ofHours(properties.getSyndicationLookbackHours()));
        List<ProcessedArticleRepository.SyndicationCandidateView> views =
                processedRepository.findRecentSyndicationCandidates(cutoff, PageRequest.of(0, SYNDICATION_BATCH_LIMIT));
        List<SyndicationCandidate> entries = new ArrayList<>();
        if (views != null) {
            for (ProcessedArticleRepository.SyndicationCandidateView v : views) {
                entries.add(new SyndicationCandidate(
                        v.getId(),
                        v.getTitle(),
                        v.getSyndicationClusterId(),
                        v.getSyndicatedSourceCount(),
                        tokenizeTitle(v.getTitle())
                ));
            }
        }
        return new SyndicationBatchContext(entries);
    }

    /**
     * Analyzes an article for exact and syndicated duplication against recent processed stories.
     */
    public DuplicateAnalysisDto analyze(
            String canonicalUrl,
            String title,
            Instant publishedAt
    ) {
        return analyze(canonicalUrl, title, publishedAt, null);
    }

    /**
     * Batch-optimized overload that reuses preloaded {@link SyndicationBatchContext} candidates.
     */
    public DuplicateAnalysisDto analyze(
            String canonicalUrl,
            String title,
            Instant publishedAt,
            SyndicationBatchContext batchContext
    ) {
        // 1. Exact Duplicate Check by canonical URL
        String normalizedUrl = identityEngine.normalizeUrl(canonicalUrl);
        List<ProcessedArticleEntity> exactMatches = processedRepository.findByCanonicalUrl(normalizedUrl);
        if (!exactMatches.isEmpty()) {
            ProcessedArticleEntity root = exactMatches.get(0);
            return new DuplicateAnalysisDto(
                    true,
                    root.isSyndicated(),
                    root.getSyndicationClusterId(),
                    1.0,
                    root.getSyndicatedSourceCount(),
                    root.getId()
            );
        }

        Set<String> targetTokens = tokenizeTitle(title);

        if (batchContext != null) {
            SyndicationCandidate best = null;
            double highestSimilarity = 0.0;
            for (SyndicationCandidate candidate : batchContext.candidates) {
                double similarity = computeJaccardSimilarity(targetTokens, candidate.tokens);
                if (similarity >= properties.getSyndicationSimilarityThreshold() && similarity > highestSimilarity) {
                    highestSimilarity = similarity;
                    best = candidate;
                }
            }
            if (best != null) {
                String clusterId = best.clusterId;
                if (clusterId == null || clusterId.isBlank()) {
                    clusterId = generateClusterId(best.title);
                    best.clusterId = clusterId;
                }
                best.sourceCount = best.sourceCount + 1;
                processedRepository.updateSyndicationRoot(best.id, clusterId, best.sourceCount, Instant.now());
                return new DuplicateAnalysisDto(
                        false,
                        true,
                        clusterId,
                        highestSimilarity,
                        best.sourceCount,
                        best.id
                );
            }
            return new DuplicateAnalysisDto(false, false, null, 0.0, 1, null);
        }

        // Fallback path for direct single-article callers / legacy unit tests
        Instant lookbackCutoff = (publishedAt != null ? publishedAt : Instant.now())
                .minus(Duration.ofHours(properties.getSyndicationLookbackHours()));

        List<ProcessedArticleEntity> recentArticles = processedRepository.findRecentCandidatesForSyndication(lookbackCutoff);

        ProcessedArticleEntity bestSyndicatedMatch = null;
        double highestSimilarity = 0.0;

        for (ProcessedArticleEntity candidate : recentArticles) {
            Set<String> candidateTokens = tokenizeTitle(candidate.getTitle());
            double similarity = computeJaccardSimilarity(targetTokens, candidateTokens);

            if (similarity >= properties.getSyndicationSimilarityThreshold() && similarity > highestSimilarity) {
                highestSimilarity = similarity;
                bestSyndicatedMatch = candidate;
            }
        }

        if (bestSyndicatedMatch != null) {
            String clusterId = bestSyndicatedMatch.getSyndicationClusterId();
            if (clusterId == null || clusterId.isBlank()) {
                clusterId = generateClusterId(bestSyndicatedMatch.getTitle());
                bestSyndicatedMatch.setSyndicated(true);
                bestSyndicatedMatch.setSyndicationClusterId(clusterId);
                bestSyndicatedMatch.setSyndicatedSourceCount(bestSyndicatedMatch.getSyndicatedSourceCount() + 1);
                processedRepository.save(bestSyndicatedMatch);
            } else {
                bestSyndicatedMatch.setSyndicatedSourceCount(bestSyndicatedMatch.getSyndicatedSourceCount() + 1);
                processedRepository.save(bestSyndicatedMatch);
            }

            return new DuplicateAnalysisDto(
                    false,
                    true,
                    clusterId,
                    highestSimilarity,
                    bestSyndicatedMatch.getSyndicatedSourceCount(),
                    bestSyndicatedMatch.getId()
            );
        }

        return new DuplicateAnalysisDto(
                false,
                false,
                null,
                0.0,
                1,
                null
        );
    }

    public Set<String> tokenizeTitle(String title) {
        if (title == null || title.isBlank()) return Collections.emptySet();
        String[] words = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ").split("\\s+");
        Set<String> tokens = new TreeSet<>();
        for (String w : words) {
            if (w.length() > 2 && !STOPWORDS.contains(w)) {
                tokens.add(w);
            }
        }
        return tokens;
    }

    public double computeJaccardSimilarity(Set<String> setA, Set<String> setB) {
        if (setA.isEmpty() || setB.isEmpty()) return 0.0;
        int intersection = 0;
        for (String s : setA) {
            if (setB.contains(s)) {
                intersection++;
            }
        }
        int union = setA.size() + setB.size() - intersection;
        return (union > 0) ? (double) intersection / union : 0.0;
    }

    private String generateClusterId(String seedTitle) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(seedTitle.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return "syn-" + hex.substring(0, 16);
        } catch (Exception e) {
            return "syn-" + UUID.randomUUID().toString().substring(0, 8);
        }
    }
}
