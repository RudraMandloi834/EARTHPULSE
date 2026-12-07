package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.service.ArticleIdentityEngine;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.DuplicateAnalysisDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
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

    /**
     * Analyzes an article for exact and syndicated duplication against recent processed stories.
     */
    public DuplicateAnalysisDto analyze(
            String canonicalUrl,
            String title,
            Instant publishedAt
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

        // 2. Syndication / Near-Duplicate Detection (Wire agency reports across publishers)
        Instant lookbackCutoff = (publishedAt != null ? publishedAt : Instant.now())
                .minus(Duration.ofHours(properties.getSyndicationLookbackHours()));

        List<ProcessedArticleEntity> recentArticles = processedRepository.findRecentCandidatesForSyndication(lookbackCutoff);
        Set<String> targetTokens = tokenizeTitle(title);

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

        // Neither duplicate nor syndicated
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
