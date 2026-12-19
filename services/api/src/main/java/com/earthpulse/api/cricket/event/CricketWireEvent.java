package com.earthpulse.api.cricket.event;

import java.time.Instant;

/** Cross-instance NOTIFY payload. Only compact metadata and score state. */
public record CricketWireEvent(String id,
                               CricketChangeType type,
                               String matchId,
                               String provider,
                               Instant providerRecordedAt,
                               Instant fetchedAt,
                               CricketEventPayload payload) {

    public CricketChangeEvent toEvent() {
        return new CricketChangeEvent(id, type, matchId, provider, providerRecordedAt, fetchedAt, payload);
    }
}
