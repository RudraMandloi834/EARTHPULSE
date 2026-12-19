package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Deterministic featured ranking result for one match, computed by the pure
 * {@code FeaturedMatchRanker} from verified persisted metadata only.
 *
 * <p>Every field is derived from CHECK-constrained classification columns,
 * canonical team identity, the series text, and the canonical schedule. No
 * popularity, demand, or audience metric exists anywhere in this value.</p>
 *
 * @param tier        stable machine-readable tier code
 * @param tierWeight  importance weight (editorial policy constant, documented in
 *                    {@code docs/featured-countdown/PHASE1_AUDIT_AND_RANKING_SPEC.md})
 * @param timingBonus lifecycle/timing bonus applied at scoring time
 * @param score       total deterministic score ({@code tierWeight + timingBonus})
 * @param explanation human-readable reason built strictly from verified facts
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FeaturedRanking(
        String tier,
        int tierWeight,
        int timingBonus,
        int score,
        String explanation) {
}
