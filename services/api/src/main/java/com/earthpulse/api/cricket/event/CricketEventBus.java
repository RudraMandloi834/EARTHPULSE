package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * Local fan-out plus a compact PostgreSQL NOTIFY so clients connected to
 * another API instance receive the same material change. Local delivery never
 * depends on the NOTIFY hop succeeding.
 */
@Service
public class CricketEventBus {

    private static final Logger log = LoggerFactory.getLogger(CricketEventBus.class);
    private static final int MAX_NOTIFY_BYTES = 7_500;

    private final CricketSseService sseService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final CricketSseProperties properties;

    public CricketEventBus(CricketSseService sseService, JdbcTemplate jdbcTemplate,
                           ObjectMapper objectMapper, CricketSseProperties properties) {
        this.sseService = sseService;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public void publish(CricketChangeEvent event) {
        if (event == null) {
            return;
        }
        sseService.deliver(event);
        if (properties.isCrossInstanceEnabled()) {
            notifyOtherInstances(event.toWire());
        }
    }

    public void deliverRemote(CricketWireEvent wireEvent) {
        if (wireEvent == null) {
            return;
        }
        sseService.deliverRemote(wireEvent.toEvent());
    }

    private void notifyOtherInstances(CricketWireEvent wireEvent) {
        try {
            String json = objectMapper.writeValueAsString(wireEvent);
            if (json.getBytes(StandardCharsets.UTF_8).length > MAX_NOTIFY_BYTES) {
                log.warn("Cricket event {} skipped for cross-instance notify: payload too large",
                        wireEvent.id());
                return;
            }
            jdbcTemplate.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
                try (var statement = connection.prepareStatement("SELECT pg_notify('cricket_events', ?)")) {
                    statement.setString(1, json);
                    statement.execute();
                }
                return null;
            });
        } catch (Exception e) {
            // Cross-instance delivery is best-effort; local clients already
            // received the event. Never log the payload or credentials.
            log.warn("Cricket cross-instance notify failed: {}", e.getClass().getSimpleName());
        }
    }
}
