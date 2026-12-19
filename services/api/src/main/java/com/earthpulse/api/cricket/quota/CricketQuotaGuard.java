package com.earthpulse.api.cricket.quota;

import com.earthpulse.api.cricket.model.CricketProvider;

/**
 * Cricket-only request budget guard. Implementations must never log or expose
 * provider credentials. The no-op implementation is used only by isolated unit
 * tests that do not exercise accounting.
 */
public interface CricketQuotaGuard {

    void acquire(CricketProvider provider, boolean priority);

    default void acquire(CricketProvider provider, boolean priority, String reason) {
        acquire(provider, priority);
    }

    default boolean hasNormalBudget(CricketProvider provider) {
        return true;
    }

    void recordSuccess(CricketProvider provider);

    void recordFailure(CricketProvider provider, boolean rateLimited);

    CricketQuotaGuard NO_OP = new CricketQuotaGuard() {
        @Override
        public void acquire(CricketProvider provider, boolean priority) {
            // no accounting in isolated tests
        }

        @Override
        public void recordSuccess(CricketProvider provider) {
            // no accounting in isolated tests
        }

        @Override
        public void recordFailure(CricketProvider provider, boolean rateLimited) {
            // no accounting in isolated tests
        }
    };
}
