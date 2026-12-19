package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CricketSseServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-13T12:00:00Z");

    private final CricketSseProperties properties = new CricketSseProperties();
    private final List<RecordingEmitter> emitters = new ArrayList<>();
    private final MutableClock clock = new MutableClock(T0);
    private ScheduledExecutorService scheduler;
    private CricketSseService service;

    @BeforeEach
    void setUp() {
        properties.setMaxClients(4);
        properties.setQueueCapacity(8);
        properties.setHeartbeatMs(15_000L);
        properties.setDispatchIntervalMs(60_000L);
        properties.setDispatchBatch(16);
        scheduler = Executors.newSingleThreadScheduledExecutor();
        service = new CricketSseService(properties, event -> { }, new SimpleMeterRegistry(),
                scheduler, directExecutor(), clock, id -> recordingEmitter());
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
        scheduler.shutdownNow();
    }

    @Test
    @DisplayName("A new connection immediately receives a connected status event")
    void initialConnectionEvent() {
        SseEmitter emitter = service.register(null);

        assertThat(emitter).isNotNull();
        assertThat(service.clientCount()).isEqualTo(1);
        assertThat(last().render()).contains("event:connected").contains("status=connected");
    }

    @Test
    @DisplayName("Material changes are delivered with their event id and type")
    void deliversMaterialChange() {
        service.register(null);
        CricketChangeEvent event = event("event-1", CricketChangeType.SCORE_UPDATED, "match-1", 120);

        service.deliver(event);

        assertThat(last().render())
                .contains("id:event-1")
                .contains("event:score.updated")
                .contains("matchId=match-1");
    }

    @Test
    @DisplayName("Re-delivering the same event id never duplicates it")
    void suppressesDuplicateEvents() {
        service.register(null);
        CricketChangeEvent event = event("event-1", CricketChangeType.SCORE_UPDATED, "match-1", 120);

        service.deliver(event);
        service.deliver(event);

        long matching = emitters.get(0).events.stream()
                .filter(rendered -> rendered.contains("id:event-1"))
                .count();
        assertThat(matching).isEqualTo(1);
    }

    @Test
    @DisplayName("Last-Event-ID replays buffered events that followed it")
    void replaysEventsAfterLastEventId() {
        service.deliver(event("event-1", CricketChangeType.SCORE_UPDATED, "match-1", 100));
        service.deliver(event("event-2", CricketChangeType.SCORE_UPDATED, "match-1", 110));

        service.register("event-1");

        List<String> rendered = emitters.get(0).events;
        assertThat(rendered).anyMatch(value -> value.contains("id:event-2"));
        assertThat(rendered).noneMatch(value -> value.contains("id:event-1"));
    }

    @Test
    @DisplayName("An unknown Last-Event-ID triggers an explicit resync instead of silent gaps")
    void unknownLastEventIdTriggersResync() {
        service.deliver(event("event-1", CricketChangeType.SCORE_UPDATED, "match-1", 100));

        service.register("expired-event");

        assertThat(emitters.get(0).events)
                .anyMatch(value -> value.contains("event:resync") && value.contains("event buffer expired"));
    }

    @Test
    @DisplayName("Heartbeat events keep idle connections alive")
    void sendsHeartbeats() {
        service.register(null);
        clock.advanceMillis(properties.getHeartbeatMs() + 1);

        service.runDispatchCycle();

        assertThat(emitters.get(0).events).anyMatch(value -> value.contains("event:heartbeat"));
    }

    @Test
    @DisplayName("A slow client is disconnected rather than growing its queue without bound")
    void disconnectsSlowClient() {
        properties.setQueueCapacity(1);
        scheduler.shutdownNow();
        service.shutdown();
        ScheduledExecutorService stalledDispatcher = Executors.newSingleThreadScheduledExecutor();
        service = new CricketSseService(properties, event -> { }, new SimpleMeterRegistry(),
                stalledDispatcher, discardingExecutor(), clock, id -> recordingEmitter());
        try {
            service.register(null);
            service.deliver(event("event-1", CricketChangeType.SCORE_UPDATED, "match-1", 100));
            service.deliver(event("event-2", CricketChangeType.SCORE_UPDATED, "match-1", 110));

            assertThat(service.clientCount()).isZero();
            assertThat(emitters.get(0).completed).isTrue();
        } finally {
            service.shutdown();
            stalledDispatcher.shutdownNow();
        }
    }

    @Test
    @DisplayName("The configured client limit rejects additional connections")
    void enforcesClientLimit() {
        properties.setMaxClients(1);
        service.register(null);

        assertThatThrownBy(() -> service.register(null))
                .isInstanceOf(CricketSseCapacityException.class);
        assertThat(service.clientCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Shutdown completes and removes every client")
    void shutdownDisconnectsClients() {
        service.register(null);

        service.shutdown();

        assertThat(service.clientCount()).isZero();
        assertThat(emitters.get(0).completed).isTrue();
    }

    @Test
    @DisplayName("The SSE service holds no database or provider dependency")
    void sseServiceDoesNotOwnDatabaseConnections() {
        for (var field : CricketSseService.class.getDeclaredFields()) {
            String type = field.getType().getName();
            assertThat(type)
                    .as("field %s", field.getName())
                    .doesNotContain("javax.sql.DataSource")
                    .doesNotContain("JdbcTemplate")
                    .doesNotContain("EntityManager")
                    .doesNotContain("Repository");
        }
    }

    private RecordingEmitter recordingEmitter() {
        RecordingEmitter emitter = new RecordingEmitter();
        emitters.add(emitter);
        return emitter;
    }

    private RecordingEmitter last() {
        return emitters.get(emitters.size() - 1);
    }

    private CricketChangeEvent event(String id, CricketChangeType type, String matchId, int total) {
        CricketEventPayload payload = new CricketEventPayload(matchId, "Alpha vs Beta",
                CricketMatchFormat.ODI, "Test ODI Series", "Ground", T0.atOffset(ZoneOffset.UTC),
                CricketMatchStatus.LIVE, new CricketScore("18.3", total, 3, null, total, 100),
                false, null, T0, T0);
        return new CricketChangeEvent(id, type, matchId, "BIGBALLS", T0, T0, payload);
    }

    private ExecutorService directExecutor() {
        return new AbstractExecutorService() {
            @Override
            public void execute(Runnable command) {
                command.run();
            }

            @Override
            public void shutdown() {
            }

            @Override
            public List<Runnable> shutdownNow() {
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return false;
            }

            @Override
            public boolean isTerminated() {
                return false;
            }

            @Override
            public boolean awaitTermination(long timeout, TimeUnit unit) {
                return true;
            }
        };
    }

    private ExecutorService discardingExecutor() {
        return new AbstractExecutorService() {
            private final AtomicBoolean shutdown = new AtomicBoolean();

            @Override
            public void execute(Runnable command) {
                // deliberately never drains, simulating a stuck client
            }

            @Override
            public void shutdown() {
                shutdown.set(true);
            }

            @Override
            public List<Runnable> shutdownNow() {
                shutdown.set(true);
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return shutdown.get();
            }

            @Override
            public boolean isTerminated() {
                return shutdown.get();
            }

            @Override
            public boolean awaitTermination(long timeout, TimeUnit unit) {
                return true;
            }
        };
    }

    static final class RecordingEmitter extends SseEmitter {
        private final List<String> events = new ArrayList<>();
        private volatile boolean completed;

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            StringBuilder rendered = new StringBuilder();
            Set<DataWithMediaType> dataToSend = builder.build();
            for (DataWithMediaType item : dataToSend) {
                Object data = item.getData();
                rendered.append(data == null ? "" : data.toString());
            }
            events.add(rendered.toString());
        }

        @Override
        public void complete() {
            completed = true;
            super.complete();
        }

        String render() {
            return String.join("\n", events);
        }
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceMillis(long millis) {
            instant = instant.plusMillis(millis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
