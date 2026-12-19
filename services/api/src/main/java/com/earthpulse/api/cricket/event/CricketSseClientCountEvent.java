package com.earthpulse.api.cricket.event;

/**
 * Spring application event used to start/stop the PostgreSQL LISTEN bridge
 * only while this instance actually has SSE clients. It intentionally avoids
 * a hard dependency cycle between the SSE service and the bridge.
 */
public record CricketSseClientCountEvent(int clientCount) {
}
