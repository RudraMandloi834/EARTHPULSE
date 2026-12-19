package com.earthpulse.api.cricket.event;

/**
 * Raised when the configured concurrent SSE client limit is reached. Handled
 * as a 503 without exposing internals.
 */
public class CricketSseCapacityException extends RuntimeException {

    public CricketSseCapacityException(int maxClients) {
        super("cricket SSE client limit reached (" + maxClients + ")");
    }
}
