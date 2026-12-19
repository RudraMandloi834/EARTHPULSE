package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/**
 * The single featured ("next big match") selection served by
 * {@code GET /api/v1/cricket/matches/featured}.
 *
 * <p>Every value is read from verified persisted state: the normalized match
 * row, canonical team identity, the series record, and provider health. When no
 * candidate qualifies, the read service returns a {@code null} payload with
 * {@code availability=EMPTY} instead of inventing a fixture.</p>
 *
 * <p>{@code scheduledAtUtc} is the canonical schedule normalized to UTC
 * (offset zero) so clients can run an absolute-epoch countdown. The raw stored
 * offset is intentionally not exposed; {@code displayTimezone} carries the
 * platform display zone (Asia/Kolkata / IST) for date-labelling parity with the
 * rest of the cricket API.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FeaturedMatch(
        String matchId,
        FeaturedTeamRef homeTeam,
        FeaturedTeamRef awayTeam,
        CricketMatchFormat format,
        String seriesName,
        String seriesId,
        Integer seriesSeason,
        String venue,
        OffsetDateTime scheduledAtUtc,
        String displayTimezone,
        String displayTimezoneLabel,
        CricketMatchStatus matchStatus,
        String matchPhase,
        FeaturedLifecycle lifecycleState,
        FeaturedRanking ranking) {
}
