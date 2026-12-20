package com.earthpulse.api.cricket.scheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
        CricketBackoffPolicy policy = new CricketBackoffPolicy(10_000, 10_000, 0, 0.20);

        for (int i = 0; i < 100; i++) {
            Duration delay = policy.nextDelay(1, false);
            assertThat(delay).isBetween(Duration.ofMillis(8_000), Duration.ofMillis(12_000));
        }
    }

    @Test
    @DisplayName("Production constructor survives a runtime without the L32X64MixRandom implementation")
    void productionConstructorWorksWhenDefaultRandomAlgorithmIsUnavailable() throws Exception {
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(
                javaBin,
                "--limit-modules", "java.base",
                "-cp", System.getProperty("java.class.path"),
                CricketBackoffPolicyRuntimeProbe.class.getName())
                .redirectErrorStream(true)
                .start();

        String output;
        try (var in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertThat(finished).as("probe JVM should exit within timeout").isTrue();
        assertThat(process.exitValue())
                .as("probe JVM output:\n%s", output)
                .isZero();
        assertThat(output).contains("OK");
    }

    @Test
    @DisplayName("Shared policy instance is thread-safe and jitter remains bounded under concurrency")
    void concurrentJitterCallsStayBounded() throws Exception {
        CricketBackoffPolicy policy = new CricketBackoffPolicy(10_000, 20_000, 0, 0.20);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<List<Duration>>> tasks = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                tasks.add(() -> {
                    List<Duration> delays = new ArrayList<>();
                    for (int i = 0; i < 100; i++) {
                        delays.add(policy.nextDelay(1, false));
                    }
                    return delays;
                });
            }
            for (Future<List<Duration>> future : pool.invokeAll(tasks)) {
                for (Duration delay : future.get()) {
                    assertThat(delay).isBetween(Duration.ofMillis(8_000), Duration.ofMillis(12_000));
                }
            }
        } finally {
            pool.shutdownNow();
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
