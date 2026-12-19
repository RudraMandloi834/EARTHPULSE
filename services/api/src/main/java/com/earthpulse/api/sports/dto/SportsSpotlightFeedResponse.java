package com.earthpulse.api.sports.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * The cached, ranked, unified Sports Spotlight feed.
 *
 * <p>Served from the crawler database and the cricket provider architecture —
 * one bounded request per client refresh window, never per carousel rotation.
 * {@code meta} makes coverage honest: {@code verifiedSportsArticlesAvailable}
 * counts the crawler-verified sports articles considered for this window,
 * {@code newsConsidered} how many of those survived classification and
 * {@code newsCardsIncluded} how many news cards the ranked feed actually
 * carries.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SportsSpotlightFeedResponse(
        String status,
        Instant generatedAt,
        String cacheState,
        List<SportsSpotlightItem> items,
        SportsSpotlightMeta meta
) {

    /** Transparent feed provenance and coverage counters. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SportsSpotlightMeta(
            int verifiedSportsArticlesAvailable,
            int newsConsidered,
            int newsCardsIncluded,
            int matchesIncluded,
            int candidatesWindow,
            boolean cricketAvailable,
            String notice
    ) {
    }
}
