package com.earthpulse.api.cricket.scheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;

class CricketBackoffPolicyTest {

    @Test
    @DisplayName("Backoff grows exponentially and never exceeds the configured maximum")
    void boundedExponentialBackoff() {
        CricketBackoffPolicy policy = new CricketBackoffPolicy(1_000, 20_000, 60_000, 0.0, fixedRandom());

        assertThat(policy.nextDelay(1, false)).isEqualTo(Duration.ofSeconds(1));
        assertThat(policy.nextDelay(2, false)).isEqualTo(Duration.ofSeconds(2));
        assertThat(policy.nextDelay(3, false)).isEqualTo(Duration.ofSeconds(4));
        assertThat(policy.nextDelay(10, false)).isEqualTo(Duration.ofSeconds(20));
        assertThat(policy.nextDelay(100, false)).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("Rate limiting starts at the floor and remains bounded")
    void rateLimitedFloor() {
        CricketBackoffPolicy policy = new CricketBackoffPolicy(1_000, 20_000, 10_000, 0.0, fixedRandom());

        assertThat(policy.nextDelay(1, true)).isEqualTo(Duration.ofSeconds(10));
        assertThat(policy.nextDelay(2, true)).isEqualTo(Duration.ofSeconds(10));
        assertThat(policy.nextDelay(5, true)).isEqualTo(Duration.ofSeconds(16));
        assertThat(policy.nextDelay(50, true)).isEqualTo(Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("Jitter stays within +/-20 percent of the capped delay")
    void jitterIsBounded() {
        CricketBackoffPolicy policy = new CricketBackoffPolicy(10_000, 10_000, 0, 0.20,
                RandomGenerator.getDefault());

        for (int i = 0; i < 100; i++) {
            Duration delay = policy.nextDelay(1, false);
            assertThat(delay).isBetween(Duration.ofMillis(8_000), Duration.ofMillis(12_000));
        }
    }

    private RandomGenerator fixedRandom() {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return 0L;
            }

            @Override
            public long nextLong(long bound) {
                return 0L;
            }

            @Override
            public long nextLong(long origin, long bound) {
                return origin;
            }
        };
    }
}
