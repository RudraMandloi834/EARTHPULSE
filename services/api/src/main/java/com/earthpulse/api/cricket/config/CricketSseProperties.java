package com.earthpulse.api.cricket.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cricket SSE limits. All values are bounded so a disconnected or slow browser
 * cannot create unbounded queues, threads or memory.
 */
@Component
public class CricketSseProperties {

    @Value("${CRICKET_SSE_MAX_CLIENTS:32}")
    private int maxClients = 32;

    @Value("${CRICKET_SSE_QUEUE_CAPACITY:64}")
    private int queueCapacity = 64;

    @Value("${CRICKET_SSE_EVENT_BUFFER:200}")
    private int eventBuffer = 200;

    @Value("${CRICKET_SSE_HEARTBEAT_MS:15000}")
    private long heartbeatMs = 15_000L;

    @Value("${CRICKET_SSE_DISPATCH_INTERVAL_MS:250}")
    private long dispatchIntervalMs = 250L;

    @Value("${CRICKET_SSE_DISPATCH_BATCH:32}")
    private int dispatchBatch = 32;

    @Value("${CRICKET_SSE_CROSS_INSTANCE_ENABLED:true}")
    private boolean crossInstanceEnabled = true;

    public int getMaxClients() {
        return maxClients;
    }

    public void setMaxClients(int maxClients) {
        this.maxClients = Math.max(1, Math.min(maxClients, 256));
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = Math.max(1, Math.min(queueCapacity, 1_000));
    }

    public int getEventBuffer() {
        return eventBuffer;
    }

    public void setEventBuffer(int eventBuffer) {
        this.eventBuffer = Math.max(1, Math.min(eventBuffer, 2_000));
    }

    public long getHeartbeatMs() {
        return heartbeatMs;
    }

    public void setHeartbeatMs(long heartbeatMs) {
        this.heartbeatMs = Math.max(1_000L, heartbeatMs);
    }

    public long getDispatchIntervalMs() {
        return dispatchIntervalMs;
    }

    public void setDispatchIntervalMs(long dispatchIntervalMs) {
        this.dispatchIntervalMs = Math.max(50L, dispatchIntervalMs);
    }

    public int getDispatchBatch() {
        return dispatchBatch;
    }

    public void setDispatchBatch(int dispatchBatch) {
        this.dispatchBatch = Math.max(1, Math.min(dispatchBatch, 256));
    }

    public boolean isCrossInstanceEnabled() {
        return crossInstanceEnabled;
    }

    public void setCrossInstanceEnabled(boolean crossInstanceEnabled) {
        this.crossInstanceEnabled = crossInstanceEnabled;
    }
}
