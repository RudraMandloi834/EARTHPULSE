package com.earthpulse.api.cricket.event;

import java.time.Instant;

/**
 * Immutable SSE change event. {@code id} is stable across the local buffer and
 * the PostgreSQL NOTIFY hop so reconnect/replay can use {@code Last-Event-ID}.
 */
public record CricketChangeEvent(String id,
                                 CricketChangeType type,
                                 String matchId,
                                 String provider,
                                 Instant providerRecordedAt,
                                 Instant fetchedAt,
                                 CricketEventPayload payload) {

    /** Compact wire form for PostgreSQL NOTIFY (well below the 8 KB limit). */
    public CricketWireEvent toWire() {
        return new CricketWireEvent(id, type, matchId, provider, providerRecordedAt, fetchedAt, payload);
    }
}
