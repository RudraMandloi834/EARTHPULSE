package com.earthpulse.api.sports.service;

import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.sports.model.SportsClassification;
import com.earthpulse.api.sports.model.SportsTopic;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Read-time sports sub-topic classifier.
 *
 * <p>The first-party crawler already assigns the canonical SPORTS article
 * category (see {@link ProcessingCategory#SPORTS}). This component refines that
 * classification to the concrete sport and provides the conservative
 * include/exclude gate for the Sports Spotlight feed.</p>
 *
 * <p>Design rules (all deterministic, no model calls):</p>
 * <ul>
 *   <li>Title signals count fully (1.0), the publisher's own URL taxonomy
 *       counts 0.8 and summary signals count 0.4 — the headline is the
 *       strongest evidence of what an article is about.</li>
 *   <li>A SPORTS primary (or matched secondary) category is positive evidence,
 *       but never sufficient alone: the article must still carry at least one
 *       sport identity signal.</li>
 *   <li>Articles whose headline carries a contaminating context (politics,
 *       celebrity, gambling promotion, disaster) are excluded outright unless
 *       the headline itself is unambiguously about the sport (two or more
 *       sport identity terms).</li>
 *   <li>Only genuinely sports-related articles are returned; everything else
 *       gets an empty result and is excluded from the feed.</li>
 * </ul>
 */
@Service
public class SportsArticleClassifier {

    /** Contaminating contexts that suppress weak or second-hand sports evidence. */
    private static final List<String> CONTAMINANT_KEYWORDS = List.of(
            "election", "parliament", "prime minister", "president of", "cabinet",
            "legislation", "bollywood", "box office", "film", "actor", "actress",
            "netflix", "ott release", "album",
            "betting odds", "casino", "promo code", "fantasy app", "sign-up bonus",
            "advertorial", "sponsored content", "press release", "coupon",
            "discount code", "free trial", "sign-up offer",
            "earthquake", "flood", "terror attack", "murder",
            // Hindi equivalents of the same contaminating contexts.
            "चुनाव", "संसद", "प्रधानमंत्री", "सरकार", "बॉलीवुड", "फिल्म", "अभिनेता", "अभिनेत्री",
            "सट्टा", "जुआ", "भूकंप", "बाढ़"
    );

    private static final String SPORTS_CATEGORY = ProcessingCategory.SPORTS.getId();

    /** Evidence weight of each surface. */
    private static final double TITLE_WEIGHT = 1.0;
    private static final double URL_WEIGHT = 1.0;
    private static final double SUMMARY_WEIGHT = 0.4;

    private record TopicEvidence(
            SportsTopic topic,
            int titleSignals,
            int summarySignals,
            int urlSignals,
            int longestSignalLength,
            List<String> signalLabels
    ) {
        double score() {
            return TITLE_WEIGHT * titleSignals
                    + SUMMARY_WEIGHT * summarySignals
                    + URL_WEIGHT * urlSignals;
        }
    }

    /**
     * Classifies one article. Returns empty when the article is not genuinely
     * sports-related or the evidence is too weak.
     *
     * @param title             article headline (strongest evidence surface)
     * @param summary           article summary, may be null
     * @param primaryCategory   canonical category, e.g. {@code SPORTS}
     * @param matchedCategories secondary categories, may be null
     */
    public Optional<SportsClassification> classify(String title,
                                                   String summary,
                                                   String primaryCategory,
                                                   Collection<String> matchedCategories) {
        return classify(title, summary, primaryCategory, matchedCategories, null);
    }

    /**
     * Classifies one article, additionally using the publisher's own URL
     * taxonomy (for example {@code /sports/cricket/}) as a metadata signal.
     */
    public Optional<SportsClassification> classify(String title,
                                                   String summary,
                                                   String primaryCategory,
                                                   Collection<String> matchedCategories,
                                                   String canonicalUrl) {
        String normalizedTitle = SportsTopic.normalize(title);
        if (normalizedTitle.isBlank()) {
            return Optional.empty();
        }
        String normalizedSummary = SportsTopic.normalize(summary);

        boolean primaryIsSports = SPORTS_CATEGORY.equalsIgnoreCase(
                primaryCategory == null ? "" : primaryCategory.trim());
        boolean secondaryIsSports = matchedCategories != null && matchedCategories.stream()
                .anyMatch(category -> category != null
                        && SPORTS_CATEGORY.equalsIgnoreCase(category.trim()));
        boolean sportsCategorised = primaryIsSports || secondaryIsSports;
        boolean contaminated = containsAny(normalizedTitle, CONTAMINANT_KEYWORDS);

        TopicEvidence best = bestEvidence(normalizedTitle, normalizedSummary, canonicalUrl);
        if (best == null) {
            // A crawler-verified SPORTS article published under the publisher's
            // own /sport/ or /sports/ URL taxonomy is still genuinely sports
            // coverage even when the headline is too generic or non-Latin for a
            // sport-specific keyword. It is not breaking-eligible and stays in
            // the conservative "other sports" bucket.
            if (sportsCategorised && !contaminated && hasSportsUrlTaxonomy(canonicalUrl)) {
                return Optional.of(SportsClassification.of(
                        SportsTopic.OTHER_SPORTS, 0.35, List.of("url:/sport/"), false));
            }
            return Optional.empty();
        }

        // Acceptance gate.
        boolean accepted;
        if (contaminated) {
            // A contaminating headline context (politics, celebrity gossip,
            // gambling promotion, disaster) only survives when the headline is
            // unambiguously about the sport itself.
            accepted = best.titleSignals() >= 2;
        } else if (sportsCategorised) {
            // The crawler classified this as SPORTS and at least one sport
            // identity signal (headline, URL taxonomy or summary) confirms it.
            accepted = best.titleSignals() + best.urlSignals() + best.summarySignals() >= 1;
        } else {
            // Uncategorised: require headline evidence reinforced by another
            // surface.
            accepted = best.titleSignals() >= 1 && best.score() >= 1.4;
        }
        if (!accepted) {
            return Optional.empty();
        }

        double confidence = Math.min(1.0, best.score() / 3.0 + (sportsCategorised ? 0.25 : 0.0));
        // Breaking-grade evidence requires headline-level sport terms on a
        // crawler-verified sports article without a contaminating context.
        boolean breakingEligible = sportsCategorised && best.titleSignals() >= 1 && !contaminated;
        return Optional.of(SportsClassification.of(best.topic(), confidence,
                best.signalLabels(), breakingEligible));
    }

    private TopicEvidence bestEvidence(String normalizedTitle, String normalizedSummary,
                                       String canonicalUrl) {
        TopicEvidence best = null;
        for (SportsTopic topic : SportsTopic.values()) {
            List<String> titleSignals = topic.matchedKeywords(normalizedTitle, 5);
            List<String> summarySignals = topic.matchedKeywords(normalizedSummary, 5);
            List<String> urlSignals = topic.matchedUrlTokens(canonicalUrl, 3);
            if (titleSignals.isEmpty() && summarySignals.isEmpty() && urlSignals.isEmpty()) {
                continue;
            }
            List<String> labels = new ArrayList<>(titleSignals);
            for (String keyword : urlSignals) {
                labels.add(keyword + " (url)");
            }
            for (String keyword : summarySignals) {
                if (!titleSignals.contains(keyword)) {
                    labels.add(keyword + " (summary)");
                }
            }
            // The specificity tie-break uses the raw signal length, so a URL
            // token is not artificially favoured by its display suffix.
            int longest = 0;
            for (String signal : titleSignals) {
                longest = Math.max(longest, signal.length());
            }
            for (String signal : urlSignals) {
                longest = Math.max(longest, signal.length());
            }
            for (String signal : summarySignals) {
                longest = Math.max(longest, signal.length());
            }
            TopicEvidence evidence = new TopicEvidence(
                    topic, titleSignals.size(), summarySignals.size(), urlSignals.size(),
                    longest, List.copyOf(labels));
            // The most specific evidence wins: score first, then the longest
            // matched term (so "world cup qualifier" stays football while a
            // plain "world cup" is cricket).
            if (best == null
                    || evidence.score() > best.score()
                    || (evidence.score() == best.score()
                        && evidence.longestSignalLength() > best.longestSignalLength())) {
                best = evidence;
            }
        }
        return best;
    }

    /** Generic sports section path used only as a last-resort signal. */
    private static boolean hasSportsUrlTaxonomy(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String path = url.toLowerCase(Locale.ROOT);
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) {
            path = path.substring(0, queryIndex);
        }
        return path.contains("/sport/") || path.contains("/sports/");
    }

    private static boolean containsAny(String normalizedText, List<String> keywords) {
        for (String keyword : keywords) {
            String target = " " + keyword.toLowerCase(Locale.ROOT) + " ";
            if (normalizedText.contains(target)) {
                return true;
            }
        }
        return false;
    }
}
