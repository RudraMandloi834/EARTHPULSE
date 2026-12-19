package com.earthpulse.api.processing.stage;

import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.CategoryMatchDto;
import com.earthpulse.api.processing.model.ProcessingCategory;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Stage C: Deterministic Multi-Label Category Classification Engine.
 * Scores articles across the 14 canonical news intelligence categories using
 * weighted title, body, and feed category hints without AI/ML.
 */
@Component
public class CategoryClassificationStage {

    private final ProcessingProperties properties;

    public record ClassificationResult(
            ProcessingCategory primaryCategory,
            double primaryConfidence,
            List<CategoryMatchDto> matchedCategories
    ) {}

    public CategoryClassificationStage(ProcessingProperties properties) {
        this.properties = properties;
    }

    /**
     * Classifies an article given its title, description, and source feed category hint.
     */
    public ClassificationResult classify(String title, String description, String feedCategoryHint) {
        return classify(title, description, feedCategoryHint, null);
    }

    /**
     * Classifies an article using the publisher's URL section taxonomy as an
     * additional metadata signal (for example {@code /sports/cricket/...}).
     */
    public ClassificationResult classify(String title, String description,
                                         String feedCategoryHint, String canonicalUrl) {
        // Keep Unicode letters and combining marks so non-Latin sports coverage
        // (for example Hindi cricket headlines) is not flattened to spaces.
        String titleClean = " " + (title != null ? title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}\\s]", " ") : "") + " ";
        String descClean = " " + (description != null ? description.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}\\s]", " ") : "") + " ";
        String feedHintClean = (feedCategoryHint != null) ? feedCategoryHint.trim().toLowerCase(Locale.ROOT) : "";

        Map<ProcessingCategory, Double> scores = new EnumMap<>(ProcessingCategory.class);
        Map<ProcessingCategory, List<String>> matchedKeywordsMap = new EnumMap<>(ProcessingCategory.class);

        for (ProcessingCategory cat : ProcessingCategory.values()) {
            if (cat == ProcessingCategory.GENERAL_NEWS) continue;

            double score = 0.0;
            List<String> matchedKeywords = new ArrayList<>();

            // 1. Primary keywords (high specificity, e.g. "artificial intelligence", "cyclonic storm")
            for (String kw : cat.getPrimaryKeywords()) {
                String target = " " + kw.toLowerCase(Locale.ROOT) + " ";
                if (titleClean.contains(target)) {
                    score += 3.5;
                    matchedKeywords.add("title:" + kw);
                } else if (descClean.contains(target)) {
                    score += 2.0;
                    matchedKeywords.add("desc:" + kw);
                }
            }

            // 2. Secondary keywords (e.g. "stocks", "flood", "court")
            for (String kw : cat.getSecondaryKeywords()) {
                String target = " " + kw.toLowerCase(Locale.ROOT) + " ";
                if (titleClean.contains(target)) {
                    score += 1.5;
                    matchedKeywords.add("title:" + kw);
                } else if (descClean.contains(target)) {
                    score += 0.8;
                    matchedKeywords.add("desc:" + kw);
                }
            }

            // 3. Feed Category Hint matching
            if (!feedHintClean.isBlank()) {
                for (String hint : cat.getFeedCategoryHints()) {
                    if (feedHintClean.contains(hint) || hint.contains(feedHintClean)) {
                        score += 3.0;
                        matchedKeywords.add("feedHint:" + hint);
                        break;
                    }
                }
            }

            if (score > 0.0) {
                scores.put(cat, score);
                matchedKeywordsMap.put(cat, matchedKeywords);
            }
        }

        if (isSportsTaxonomyUrl(canonicalUrl)) {
            double score = scores.getOrDefault(ProcessingCategory.SPORTS, 0.0) + 4.0;
            scores.put(ProcessingCategory.SPORTS, score);
            List<String> kw = new ArrayList<>(matchedKeywordsMap.getOrDefault(
                    ProcessingCategory.SPORTS, new ArrayList<>()));
            kw.add("url:sports-section");
            matchedKeywordsMap.put(ProcessingCategory.SPORTS, kw);
        }

        // Rank by score
        List<Map.Entry<ProcessingCategory, Double>> sorted = scores.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .toList();

        if (sorted.isEmpty()) {
            return new ClassificationResult(
                    ProcessingCategory.GENERAL_NEWS,
                    0.25,
                    List.of(new CategoryMatchDto(ProcessingCategory.GENERAL_NEWS, 0.25, "Default general classification", Collections.emptyList()))
            );
        }

        List<CategoryMatchDto> matchedList = new ArrayList<>();
        double minThreshold = properties.getMinCategoryConfidence();

        for (Map.Entry<ProcessingCategory, Double> entry : sorted) {
            ProcessingCategory cat = entry.getKey();
            double rawScore = entry.getValue();
            // Sigmoid-like bounded confidence normalization
            double confidence = Math.min(0.99, rawScore / (rawScore + 2.5));

            if (confidence >= minThreshold || matchedList.isEmpty()) {
                List<String> kw = matchedKeywordsMap.getOrDefault(cat, Collections.emptyList());
                String explanation = String.format(Locale.ROOT, "Matched %d signal(s): %s", kw.size(), String.join(", ", kw.stream().limit(3).toList()));
                matchedList.add(new CategoryMatchDto(cat, confidence, explanation, kw));
            }
        }

        CategoryMatchDto topMatch = matchedList.get(0);
        return new ClassificationResult(topMatch.category(), topMatch.confidence(), matchedList);
    }

    /** Publisher section path such as {@code /sports/} or {@code /sport/cricket/}. */
    private static boolean isSportsTaxonomyUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String path = url.toLowerCase(Locale.ROOT);
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) {
            path = path.substring(0, queryIndex);
        }
        return path.contains("/sport/") || path.contains("/sports/")
                || path.endsWith("/sport") || path.endsWith("/sports");
    }
}
