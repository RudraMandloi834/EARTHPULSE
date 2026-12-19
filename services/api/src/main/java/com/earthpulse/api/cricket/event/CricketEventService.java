package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Builds material-change events and forwards them to the event bus. Unchanged
 * matches never reach the bus, so SSE clients do not receive duplicates.
 */
@Service
public class CricketEventService implements CricketChangePublisher {

    private final CricketEventBus eventBus;
    private final CricketEventIdGenerator idGenerator;

    public CricketEventService(CricketEventBus eventBus, CricketEventIdGenerator idGenerator) {
        this.eventBus = eventBus;
        this.idGenerator = idGenerator;
    }

    @Override
    public void matchChanged(CricketMatch before, CricketMatch after,
                             CricketProvider provider, Instant providerRecordedAt, Instant fetchedAt) {
        CricketChangeType type = CricketChangeDetector.detect(before, after);
        if (type == null || after == null) {
            return;
        }
        Instant effectiveFetchedAt = fetchedAt == null ? Instant.now() : fetchedAt;
        CricketEventPayload payload = payload(after, providerRecordedAt, effectiveFetchedAt);
        eventBus.publish(new CricketChangeEvent(
                idGenerator.next(effectiveFetchedAt), type, after.id(),
                provider == null ? null : provider.name(), providerRecordedAt, effectiveFetchedAt, payload));
    }

    @Override
    public void scorecardChanged(CricketMatch after, CricketProvider provider, Instant fetchedAt) {
        if (after == null) {
            return;
        }
        Instant effectiveFetchedAt = fetchedAt == null ? Instant.now() : fetchedAt;
        CricketEventPayload payload = payload(after, null, effectiveFetchedAt);
        eventBus.publish(new CricketChangeEvent(
                idGenerator.next(effectiveFetchedAt), CricketChangeType.SCORECARD_UPDATED, after.id(),
                provider == null ? null : provider.name(), null, effectiveFetchedAt, payload));
    }

    private CricketEventPayload payload(CricketMatch match, Instant providerRecordedAt, Instant fetchedAt) {
        return new CricketEventPayload(match.id(), match.headline(), match.format(), match.series(),
                match.venue(), match.scheduledAt(), match.status(), match.score(),
                match.scorecardAvailable(), null, providerRecordedAt, fetchedAt, match.matchPhase());
    }
}
