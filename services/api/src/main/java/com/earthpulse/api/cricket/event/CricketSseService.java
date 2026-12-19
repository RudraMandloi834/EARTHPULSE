package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bounded cricket-only SSE fan-out. The service owns no database connection
 * and performs no provider calls. Each browser has a small bounded queue; a
 * slow client is disconnected instead of allowing unbounded memory growth.
 */
@Service
public class CricketSseService {

    private static final Logger log = LoggerFactory.getLogger(CricketSseService.class);

    private final CricketSseProperties properties;
    private final ApplicationEventPublisher applicationEvents;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService dispatchExecutor;
    private final Clock clock;
    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final Deque<CricketChangeEvent> eventBuffer = new ArrayDeque<>();
    private final Object bufferLock = new Object();
    private final Object lifecycleLock = new Object();
    private final java.util.function.Function<String, SseEmitter> emitterFactory;

    private volatile ScheduledFuture<?> dispatcher;

    @Autowired
    public CricketSseService(CricketSseProperties properties,
                             ApplicationEventPublisher applicationEvents,
                             MeterRegistry meterRegistry,
                             @Qualifier("cricketSseScheduler") ScheduledExecutorService scheduler,
                             @Qualifier("cricketSseDispatchExecutor") ExecutorService dispatchExecutor) {
        this(properties, applicationEvents, meterRegistry, scheduler, dispatchExecutor,
                Clock.systemUTC(), id -> new SseEmitter(0L));
    }

    CricketSseService(CricketSseProperties properties,
                      ApplicationEventPublisher applicationEvents,
                      MeterRegistry meterRegistry,
                      ScheduledExecutorService scheduler,
                      ExecutorService dispatchExecutor,
                      Clock clock) {
        this(properties, applicationEvents, meterRegistry, scheduler, dispatchExecutor, clock,
                id -> new SseEmitter(0L));
    }

    CricketSseService(CricketSseProperties properties,
                      ApplicationEventPublisher applicationEvents,
                      MeterRegistry meterRegistry,
                      ScheduledExecutorService scheduler,
                      ExecutorService dispatchExecutor,
                      Clock clock,
                      java.util.function.Function<String, SseEmitter> emitterFactory) {
        this.properties = properties;
        this.applicationEvents = applicationEvents;
        this.scheduler = scheduler;
        this.dispatchExecutor = dispatchExecutor;
        this.clock = clock;
        this.emitterFactory = emitterFactory;
        Gauge.builder("cricket.sse.clients", clients, Map::size)
                .description("Currently connected cricket SSE clients")
                .register(meterRegistry);
    }

    public SseEmitter register(String lastEventId) {
        if (clients.size() >= properties.getMaxClients()) {
            throw new CricketSseCapacityException(properties.getMaxClients());
        }
        String clientId = UUID.randomUUID().toString();
        SseEmitter emitter = emitterFactory.apply(clientId);
        Client client = new Client(clientId, emitter, properties.getQueueCapacity());
        synchronized (lifecycleLock) {
            if (clients.size() >= properties.getMaxClients()) {
                throw new CricketSseCapacityException(properties.getMaxClients());
            }
            clients.put(client.id, client);
            ensureDispatcherStarted();
        }
        emitter.onCompletion(() -> removeClient(client));
        emitter.onTimeout(() -> removeClient(client));
        emitter.onError(error -> removeClient(client));
        publishClientCount();

        try {
            sendConnected(client);
        } catch (IOException e) {
            removeClient(client);
            throw new IllegalStateException("Cricket SSE connection could not be established");
        }

        enqueueReplay(client, lastEventId);
        dispatchAsync();
        return emitter;
    }

    /** Local delivery. Also feeds the replay buffer. */
    public void deliver(CricketChangeEvent event) {
        if (event == null || event.id() == null) {
            return;
        }
        synchronized (bufferLock) {
            if (containsEvent(event.id())) {
                return;
            }
            eventBuffer.addLast(event);
            while (eventBuffer.size() > properties.getEventBuffer()) {
                eventBuffer.removeFirst();
            }
        }
        for (Client client : clients.values()) {
            if (!client.queue.offer(new Outbound(event))) {
                log.debug("Disconnecting slow cricket SSE client {}", client.id);
                disconnect(client);
            }
        }
        dispatchAsync();
    }

    /** Delivery from PostgreSQL LISTEN; deduplicated against local events. */
    public void deliverRemote(CricketChangeEvent event) {
        deliver(event);
    }

    public int clientCount() {
        return clients.size();
    }

    public boolean hasClients() {
        return !clients.isEmpty();
    }

    /** Package-private test hook: run one dispatcher pass synchronously. */
    void runDispatchCycle() {
        if (clients.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        for (Client client : List.copyOf(clients.values())) {
            boolean pending = !client.queue.isEmpty();
            boolean heartbeatDue = !now.isBefore(client.lastSend.plusMillis(properties.getHeartbeatMs()));
            if (pending || heartbeatDue) {
                submitDrain(client);
            }
        }
    }

    /** Package-private test hook: drain one client synchronously. */
    void drainNow(Client client) {
        drain(client);
    }

    Client clientForTest(String id) {
        return clients.get(id);
    }

    @PreDestroy
    public void shutdown() {
        for (Client client : new ArrayList<>(clients.values())) {
            disconnect(client);
        }
        synchronized (lifecycleLock) {
            if (dispatcher != null) {
                dispatcher.cancel(false);
                dispatcher = null;
            }
        }
    }

    private void enqueueReplay(Client client, String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return;
        }
        List<CricketChangeEvent> replay = new ArrayList<>();
        boolean found = false;
        synchronized (bufferLock) {
            for (CricketChangeEvent event : eventBuffer) {
                if (found) {
                    replay.add(event);
                } else if (event.id().equals(lastEventId)) {
                    found = true;
                }
            }
        }
        if (!found) {
            try {
                client.emitter.send(SseEmitter.event()
                        .name("resync")
                        .data(Map.of("reason", "event buffer expired", "timestamp", clock.instant().toString()),
                                MediaType.APPLICATION_JSON));
                client.lastSend = clock.instant();
            } catch (IOException e) {
                removeClient(client);
                return;
            }
        }
        for (CricketChangeEvent event : replay) {
            if (!client.queue.offer(new Outbound(event))) {
                disconnect(client);
                return;
            }
        }
    }

    private void sendConnected(Client client) throws IOException {
        Map<String, Object> payload = Map.of(
                "status", "connected",
                "clientId", client.id,
                "timestamp", clock.instant().toString(),
                "heartbeatMs", properties.getHeartbeatMs());
        client.emitter.send(SseEmitter.event()
                .name("connected")
                .data(payload, MediaType.APPLICATION_JSON));
        client.lastSend = clock.instant();
    }

    private void submitDrain(Client client) {
        try {
            dispatchExecutor.execute(() -> drain(client));
        } catch (RejectedExecutionException e) {
            disconnect(client);
        }
    }

    private void drain(Client client) {
        if (client.closed || !client.inFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            int sent = 0;
            while (sent < properties.getDispatchBatch() && !client.closed) {
                Outbound outbound = client.queue.poll();
                if (outbound == null) {
                    break;
                }
                send(client, outbound);
                sent++;
            }
            if (!client.closed
                    && !clock.instant().isBefore(client.lastSend.plusMillis(properties.getHeartbeatMs()))) {
                sendHeartbeat(client);
            }
        } finally {
            client.inFlight.set(false);
        }
    }

    private void send(Client client, Outbound outbound) {
        try {
            client.emitter.send(SseEmitter.event()
                    .id(outbound.event.id())
                    .name(outbound.event.type().wireName())
                    .data(outbound.event.payload(), MediaType.APPLICATION_JSON));
            client.lastSend = clock.instant();
        } catch (IOException | IllegalStateException e) {
            disconnect(client);
        }
    }

    private void sendHeartbeat(Client client) {
        try {
            client.emitter.send(SseEmitter.event()
                    .name("heartbeat")
                    .data(Map.of("timestamp", clock.instant().toString()), MediaType.APPLICATION_JSON));
            client.lastSend = clock.instant();
        } catch (IOException | IllegalStateException e) {
            disconnect(client);
        }
    }

    private void removeClient(Client client) {
        if (client.closed) {
            return;
        }
        client.closed = true;
        if (clients.remove(client.id, client)) {
            client.queue.clear();
            publishClientCount();
            stopDispatcherIfIdle();
        }
    }

    private void disconnect(Client client) {
        if (client.closed) {
            return;
        }
        removeClient(client);
        try {
            client.emitter.complete();
        } catch (RuntimeException ignored) {
            // client is already gone
        }
    }

    private void ensureDispatcherStarted() {
        synchronized (lifecycleLock) {
            if (dispatcher == null) {
                dispatcher = scheduler.scheduleWithFixedDelay(this::runDispatchCycleSafely,
                        properties.getDispatchIntervalMs(), properties.getDispatchIntervalMs(),
                        TimeUnit.MILLISECONDS);
            }
        }
    }

    private void stopDispatcherIfIdle() {
        synchronized (lifecycleLock) {
            if (clients.isEmpty() && dispatcher != null) {
                dispatcher.cancel(false);
                dispatcher = null;
            }
        }
    }

    private void runDispatchCycleSafely() {
        try {
            runDispatchCycle();
        } catch (RuntimeException e) {
            log.warn("Cricket SSE dispatch cycle failed: {}", e.getClass().getSimpleName());
        }
    }

    private void dispatchAsync() {
        try {
            dispatchExecutor.execute(this::runDispatchCycle);
        } catch (RejectedExecutionException ignored) {
            // The periodic dispatcher will catch up; slow clients are dropped.
        }
    }

    private boolean containsEvent(String id) {
        for (CricketChangeEvent event : eventBuffer) {
            if (event.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    private void publishClientCount() {
        applicationEvents.publishEvent(new CricketSseClientCountEvent(clients.size()));
    }

    private record Outbound(CricketChangeEvent event) {
    }

    static final class Client {
        private final String id;
        private final SseEmitter emitter;
        private final ArrayBlockingQueue<Outbound> queue;
        private final AtomicBoolean inFlight = new AtomicBoolean();
        private volatile Instant lastSend = Instant.EPOCH;
        private volatile boolean closed;

        Client(String id, SseEmitter emitter, int queueCapacity) {
            this.id = id;
            this.emitter = emitter;
            this.queue = new ArrayBlockingQueue<>(queueCapacity);
        }
    }
}
