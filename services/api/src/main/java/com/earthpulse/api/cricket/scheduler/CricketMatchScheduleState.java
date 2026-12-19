package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.model.CricketMatchStatus;

import java.time.OffsetDateTime;

/**
 * Minimal scheduler view of a match: enough to choose an adaptive interval
 * without loading provider payloads or touching a provider.
 */
public record CricketMatchScheduleState(String matchId, CricketMatchStatus status,
                                        OffsetDateTime scheduledAt, CricketLivePhase phase,
                                        boolean priority) {
}
