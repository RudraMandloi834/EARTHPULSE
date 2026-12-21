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
 *
 * <p>Time contract: {@code scheduledAt} is always normalized to UTC (offset
 * zero). {@code actualStartAt} is only populated when a trusted provider
 * supplies an observed start instant; it is never copied from
 * {@code scheduledAt}. {@code displayTimezone}/{@code displayTimezoneLabel}
 * describe the explicit platform display zone. {@code venueTimezone} is only
 * populated from a validated provider-supplied IANA zone and is otherwise
 * null — it is never inferred from the venue name.</p>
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
        CricketStatusVerification statusVerification,
        OffsetDateTime actualStartAt,
        String displayTimezone,
        String displayTimezoneLabel,
        String venueTimezone,
        CricketMatchFreshness freshness) {

    public CricketMatch {
        scheduledAt = CricketTimeContract.normalizeUtc(scheduledAt);
        actualStartAt = CricketTimeContract.normalizeUtc(actualStartAt);
        venueTimezone = CricketTimeContract.normalizeVenueTimezone(venueTimezone);
        displayTimezone = CricketTimeContract.normalizeDisplayTimezone(displayTimezone);
        displayTimezoneLabel = CricketTimeContract.normalizeDisplayTimezoneLabel(
                displayTimezone, displayTimezoneLabel);
    }

    /** Backward-compatible 23-arg constructor preserving Phase 2 callers. */
    public CricketMatch(String id, String headline, List<TeamRef> teams, CricketMatchFormat format,
                        String series, String venue, OffsetDateTime scheduledAt, CricketMatchStatus status,
                        CricketScore score, List<CricketInnings> innings, boolean scorecardAvailable,
                        CricketProvider primaryProvider, String matchPhase,
                        String category, String scope, Boolean indiaMatch, String indiaCategory,
                        Boolean overdue, String round, CricketLinescore linescore,
                        java.time.Instant statusObservedAt, CricketProvider statusProvider,
                        CricketStatusVerification statusVerification) {
        this(id, headline, teams, format, series, venue, scheduledAt, status, score, innings,
                scorecardAvailable, primaryProvider, matchPhase, category, scope, indiaMatch, indiaCategory,
                overdue, round, linescore, statusObservedAt, statusProvider, statusVerification,
                null, CricketTimeContract.DISPLAY_TIMEZONE, CricketTimeContract.DISPLAY_TIMEZONE_LABEL,
                null, null);
    }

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
