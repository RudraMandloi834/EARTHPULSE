package com.earthpulse.api.cricket.event;

/**
 * Material cricket changes that may be pushed to SSE clients. Only persisted
 * state transitions are published; unchanged scores never produce an event.
 */
public enum CricketChangeType {
    MATCH_CREATED("match.created"),
    MATCH_STARTED("match.started"),
    MATCH_UPDATED("match.updated"),
    SCORE_UPDATED("score.updated"),
    SCORECARD_UPDATED("scorecard.updated");

    private final String wireName;

    CricketChangeType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
