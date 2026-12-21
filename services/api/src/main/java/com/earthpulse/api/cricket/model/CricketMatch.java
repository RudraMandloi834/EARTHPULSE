package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * A cricket match.
 *
 * <p>{@code matchPhase} is the normalized phase observed by the scheduler
 * ({@code LIVE}, {@code INNINGS_BREAK}, {@code RAIN_DELAY}, {@code LUNCH},
 * {@code TEA}, {@code STUMPS}, ...). Classification fields ({@code category},
 * {@code scope}, {@code indiaMatch}, {@code indiaCategory}) come directly
 * from canonical PostgreSQL team identity resolution. {@code round} and
 * {@code linescore} are exposed only when the provider supplied them.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CricketMatch(
        String id,
        String headline,
        List<TeamRef> teams,
        CricketMatchFormat format,
        String series,
        String venue,
        OffsetDateTime scheduledAt,
        CricketMatchStatus status,
        CricketScore score,
        List<CricketInnings> innings,
        boolean scorecardAvailable,
        CricketProvider primaryProvider,
        String matchPhase,
        String category,
        String scope,
        Boolean indiaMatch,
        String indiaCategory,
        Boolean overdue,
        String round,
        CricketLinescore linescore,
        java.time.Instant statusObservedAt,
        CricketProvider statusProvider,
        CricketStatusVerification statusVerification) {

    /** Backward-compatible 20-arg constructor preserving earlier Phase callers. */
    public CricketMatch(String id, String headline, List<TeamRef> teams, CricketMatchFormat format,
                        String series, String venue, OffsetDateTime scheduledAt, CricketMatchStatus status,
                        CricketScore score, List<CricketInnings> innings, boolean scorecardAvailable,
                        CricketProvider primaryProvider, String matchPhase,
                        String category, String scope, Boolean indiaMatch, String indiaCategory,
                        Boolean overdue, String round, CricketLinescore linescore) {
        this(id, headline, teams, format, series, venue, scheduledAt, status, score, innings,
                scorecardAvailable, primaryProvider, matchPhase, category, scope, indiaMatch, indiaCategory,
                overdue, round, linescore, null, null, null);
    }

    /** Backward-compatible 18-arg constructor preserving existing Phase callers. */
    public CricketMatch(String id, String headline, List<TeamRef> teams, CricketMatchFormat format,
                        String series, String venue, OffsetDateTime scheduledAt, CricketMatchStatus status,
                        CricketScore score, List<CricketInnings> innings, boolean scorecardAvailable,
                        CricketProvider primaryProvider, String matchPhase,
                        String category, String scope, Boolean indiaMatch, String indiaCategory,
                        Boolean overdue) {
        this(id, headline, teams, format, series, venue, scheduledAt, status, score, innings,
                scorecardAvailable, primaryProvider, matchPhase, category, scope, indiaMatch, indiaCategory,
                overdue, null, null, null, null, null);
    }

    /** Backward-compatible 17-arg constructor preserving Phase 5 callers. */
    public CricketMatch(String id, String headline, List<TeamRef> teams, CricketMatchFormat format,
                        String series, String venue, OffsetDateTime scheduledAt, CricketMatchStatus status,
                        CricketScore score, List<CricketInnings> innings, boolean scorecardAvailable,
                        CricketProvider primaryProvider, String matchPhase,
                        String category, String scope, Boolean indiaMatch, String indiaCategory) {
        this(id, headline, teams, format, series, venue, scheduledAt, status, score, innings,
                scorecardAvailable, primaryProvider, matchPhase, category, scope, indiaMatch, indiaCategory,
                null, null, null, null, null, null);
    }

    /** Backward-compatible 13-arg constructor preserving existing Phase 1-4 callers. */
    public CricketMatch(String id, String headline, List<TeamRef> teams, CricketMatchFormat format,
                        String series, String venue, OffsetDateTime scheduledAt, CricketMatchStatus status,
                        CricketScore score, List<CricketInnings> innings, boolean scorecardAvailable,
                        CricketProvider primaryProvider, String matchPhase) {
        this(id, headline, teams, format, series, venue, scheduledAt, status, score, innings,
                scorecardAvailable, primaryProvider, matchPhase, null, null, null, null, null, null, null,
                null, null, null);
    }

    /** Backward-compatible 12-arg constructor for callers without phase or classification. */
    public CricketMatch(String id, String headline, List<TeamRef> teams, CricketMatchFormat format,
                        String series, String venue, OffsetDateTime scheduledAt, CricketMatchStatus status,
                        CricketScore score, List<CricketInnings> innings, boolean scorecardAvailable,
                        CricketProvider primaryProvider) {
        this(id, headline, teams, format, series, venue, scheduledAt, status, score, innings,
                scorecardAvailable, primaryProvider, null, null, null, null, null, null, null, null,
                null, null, null);
    }
}
