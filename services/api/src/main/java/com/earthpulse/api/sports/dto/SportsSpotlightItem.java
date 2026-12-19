package com.earthpulse.api.sports.dto;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * One ranked entry of the unified Sports Spotlight feed.
 *
 * <p>{@code type} is one of the five supported card types:</p>
 * <ul>
 *   <li>{@code LIVE_MATCH} — verified live score from the cricket provider
 *       architecture; {@code stale} marks a snapshot that is no longer actively
 *       updating (never presented as live-updating).</li>
 *   <li>{@code UPCOMING_MATCH} — verified scheduled fixture with start time.</li>
 *   <li>{@code MATCH_RESULT} — verified terminal score; {@code winnerLabel} is
 *       only set when the provider's own result text names the team.</li>
 *   <li>{@code BREAKING_NEWS} — crawler-verified breaking/major sports story.</li>
 *   <li>{@code TRENDING_STORY} — high-evidence sports story that is important
 *       but not breaking; {@code whyItMatters} is a transparent, generated
 *       explanation of the ranking evidence, never a claim of measured
 *       popularity.</li>
 * </ul>
 *
 * <p>{@code rank}, {@code score} and {@code rankReasons} make the ordering
 * explainable; {@code eventGroupKey} groups multiple cards about the same event
 * so the rotation never shows two of them back to back.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SportsSpotlightItem(
        String type,
        String key,
        String sport,
        String sportLabel,
        String eventGroupKey,
        Double score,
        List<String> rankReasons,
        CricketMatch match,
        SportsNewsCard news,
        boolean stale,
        String winnerLabel,
        String competition,
        String venue,
        Instant startTime,
        String whyItMatters
) {

    public static final String TYPE_LIVE_MATCH = "LIVE_MATCH";
    public static final String TYPE_UPCOMING_MATCH = "UPCOMING_MATCH";
    public static final String TYPE_MATCH_RESULT = "MATCH_RESULT";
    public static final String TYPE_BREAKING_NEWS = "BREAKING_NEWS";
    public static final String TYPE_TRENDING_STORY = "TRENDING_STORY";
}
