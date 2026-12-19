package com.earthpulse.api.sports.model;

import java.util.List;

/**
 * The result of classifying one article into a sports topic.
 *
 * @param topic          the sport the article is about (never null when present)
 * @param confidence     0.0–1.0 transparent evidence strength
 * @param matchedSignals the exact keyword/field signals that produced the verdict
 * @param breakingEligible true when the evidence level is strong enough that the
 *                         article may be presented as breaking/major news
 */
public record SportsClassification(
        SportsTopic topic,
        double confidence,
        List<String> matchedSignals,
        boolean breakingEligible
) {

    public static SportsClassification of(SportsTopic topic, double confidence,
                                          List<String> matchedSignals, boolean breakingEligible) {
        return new SportsClassification(topic, confidence,
                matchedSignals == null ? List.of() : List.copyOf(matchedSignals), breakingEligible);
    }
}
