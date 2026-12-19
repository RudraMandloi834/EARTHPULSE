package com.earthpulse.api.cricket.event;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Generates event ids that are unique across instances and stable across the
 * PostgreSQL NOTIFY hop. The sequence makes ids unique within one millisecond;
 * replay uses buffer order rather than parsing the id.
 */
@Component
public class CricketEventIdGenerator {

    private final String instanceId;
    private final AtomicLong sequence = new AtomicLong();

    public CricketEventIdGenerator(@Value("${CRICKET_INSTANCE_ID:}") String configuredInstanceId) {
        String base = configuredInstanceId == null || configuredInstanceId.isBlank()
                ? UUID.randomUUID().toString().substring(0, 8)
                : configuredInstanceId.replaceAll("[^A-Za-z0-9_-]", "").substring(0,
                Math.min(16, configuredInstanceId.replaceAll("[^A-Za-z0-9_-]", "").length()));
        this.instanceId = base.isBlank() ? "node" : base;
    }

    public String next(Instant at) {
        return at.toEpochMilli() + "-" + instanceId + "-" + Long.toString(sequence.incrementAndGet(), 36);
    }

    public String instanceId() {
        return instanceId;
    }
}
