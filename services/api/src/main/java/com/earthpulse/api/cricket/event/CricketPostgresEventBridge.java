package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PostgreSQL LISTEN bridge for cross-instance cricket events.
 *
 * <p>It uses one dedicated, non-pooled connection only while this instance has
 * at least one SSE client. No connection is held per browser, and the Hikari
 * pool is not starved. When cross-instance delivery is disabled the bridge is
 * a no-op and the SSE design is explicitly single-instance.</p>
 */
@Component
public class CricketPostgresEventBridge {

    private static final Logger log = LoggerFactory.getLogger(CricketPostgresEventBridge.class);
    public static final String CHANNEL = "cricket_events";

    private final DataSourceProperties dataSourceProperties;
    private final ObjectMapper objectMapper;
    private final CricketSseService sseService;
    private final CricketSseProperties properties;
    private final CricketCacheService cacheService;
    private final AtomicBoolean running = new AtomicBoolean();

    private volatile Thread listenerThread;
    private volatile Connection connection;

    public CricketPostgresEventBridge(DataSourceProperties dataSourceProperties,
                                      ObjectMapper objectMapper,
                                      CricketSseService sseService,
                                      CricketSseProperties properties) {
        this(dataSourceProperties, objectMapper, sseService, properties, null);
    }

    @Autowired
    public CricketPostgresEventBridge(DataSourceProperties dataSourceProperties,
                                      ObjectMapper objectMapper,
                                      CricketSseService sseService,
                                      CricketSseProperties properties,
                                      CricketCacheService cacheService) {
        this.dataSourceProperties = dataSourceProperties;
        this.objectMapper = objectMapper;
        this.sseService = sseService;
        this.properties = properties;
        this.cacheService = cacheService;
    }

    @EventListener
    public void onClientCountChanged(CricketSseClientCountEvent event) {
        if (!properties.isCrossInstanceEnabled()) {
            return;
        }
        if (event.clientCount() > 0) {
            start();
        } else {
            stop();
        }
    }

    public synchronized void start() {
        if (running.get()) {
            return;
        }
        if (dataSourceProperties.getUrl() == null || dataSourceProperties.getUrl().isBlank()) {
            log.warn("Cricket cross-instance listener disabled: datasource URL is not configured");
            return;
        }
        running.set(true);
        Thread thread = new Thread(this::listenLoop, "cricket-pg-listener");
        thread.setDaemon(true);
        listenerThread = thread;
        thread.start();
    }

    public synchronized void stop() {
        if (!running.getAndSet(false)) {
            return;
        }
        closeConnection();
        Thread thread = listenerThread;
        listenerThread = null;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(1_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        stop();
    }

    public boolean isRunning() {
        return running.get();
    }

    private void listenLoop() {
        long backoffMs = 1_000L;
        while (running.get()) {
            try (Connection newConnection = openConnection()) {
                connection = newConnection;
                try (Statement statement = newConnection.createStatement()) {
                    statement.execute("LISTEN " + CHANNEL);
                }
                PGConnection pgConnection = newConnection.unwrap(PGConnection.class);
                backoffMs = 1_000L;
                log.info("Cricket cross-instance listener started");
                while (running.get()) {
                    PGNotification[] notifications = pgConnection.getNotifications(1_000);
                    if (notifications != null) {
                        for (PGNotification notification : notifications) {
                            handlePayload(notification.getParameter());
                        }
                    }
                }
            } catch (Exception e) {
                if (!running.get()) {
                    break;
                }
                log.warn("Cricket cross-instance listener reconnecting after {}",
                        e.getClass().getSimpleName());
                sleep(backoffMs);
                backoffMs = Math.min(backoffMs * 2, 30_000L);
            } finally {
                closeConnection();
            }
        }
    }

    Connection openConnection() throws Exception {
        String url = dataSourceProperties.getUrl();
        String username = dataSourceProperties.getUsername();
        String password = dataSourceProperties.getPassword();
        return DriverManager.getConnection(url, username, password);
    }

    public void handlePayload(String payload) {
        if (payload == null || payload.isBlank()) {
            return;
        }
        try {
            CricketWireEvent wire = objectMapper.readValue(payload, CricketWireEvent.class);
            if (wire.id() != null && wire.matchId() != null) {
                if (cacheService != null) {
                    cacheService.invalidateMatchRelated(wire.matchId());
                }
                sseService.deliverRemote(wire.toEvent());
            }
        } catch (Exception e) {
            log.debug("Ignoring malformed cricket cross-instance event: {}", e.getClass().getSimpleName());
        }
    }

    private void closeConnection() {
        Connection current = connection;
        connection = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception ignored) {
                // already closed
            }
        }
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
