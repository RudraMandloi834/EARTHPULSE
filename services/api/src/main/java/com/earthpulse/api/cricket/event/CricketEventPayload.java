package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScoreState;

import java.time.Instant;
import java.time.OffsetDateTime;

/**
 * Normalized, deliberately compact SSE payload. It carries the fields needed
 * to update a match card or live score without shipping full scorecards or
 * ball-by-ball history. Provider {@code recordedAt} and Earthpulse
 * {@code fetchedAt} remain distinct.
 */
public record CricketEventPayload(String matchId,
                                  String headline,
                                  CricketMatchFormat format,
                                  String series,
                                  String venue,
                                  OffsetDateTime scheduledAt,
                                  CricketMatchStatus status,
                                  CricketScore score,
                                  boolean scorecardAvailable,
                                  CricketScoreState liveState,
                                  Instant providerRecordedAt,
                                  Instant fetchedAt,
                                  String matchPhase) {

    /** Backward-compatible constructor for callers that do not carry a phase. */
    public CricketEventPayload(String matchId, String headline, CricketMatchFormat format,
                               String series, String venue, OffsetDateTime scheduledAt,
                               CricketMatchStatus status, CricketScore score,
                               boolean scorecardAvailable, CricketScoreState liveState,
                               Instant providerRecordedAt, Instant fetchedAt) {
        this(matchId, headline, format, series, venue, scheduledAt, status, score,
                scorecardAvailable, liveState, providerRecordedAt, fetchedAt, null);
    }
}
