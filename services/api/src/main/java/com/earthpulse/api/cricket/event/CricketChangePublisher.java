package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketProvider;

import java.time.Instant;

/**
 * Narrow seam used by the data service. Unit tests that do not exercise SSE
 * can use {@link #NO_OP}; production uses {@link CricketEventService}.
 */
public interface CricketChangePublisher {

    void matchChanged(CricketMatch before, CricketMatch after,
                      CricketProvider provider, Instant providerRecordedAt, Instant fetchedAt);

    void scorecardChanged(CricketMatch after, CricketProvider provider, Instant fetchedAt);

    CricketChangePublisher NO_OP = new CricketChangePublisher() {
        @Override
        public void matchChanged(CricketMatch before, CricketMatch after,
                                 CricketProvider provider, Instant providerRecordedAt, Instant fetchedAt) {
            // no events in isolated tests
        }

        @Override
        public void scorecardChanged(CricketMatch after, CricketProvider provider, Instant fetchedAt) {
            // no events in isolated tests
        }
    };
}
