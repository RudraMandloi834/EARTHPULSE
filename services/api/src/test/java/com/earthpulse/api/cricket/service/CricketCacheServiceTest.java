package com.earthpulse.api.cricket.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class CricketCacheServiceTest {

    @Test
    @DisplayName("Returns a cached value until the TTL expires")
    void expiresAfterTtl() throws Exception {
        CricketCacheService cache = new CricketCacheService(100);
        AtomicInteger loads = new AtomicInteger();

        assertThat(cache.get("key", Duration.ofMillis(80), () -> loads.incrementAndGet())).isEqualTo(1);
        assertThat(cache.get("key", Duration.ofMillis(80), () -> loads.incrementAndGet())).isEqualTo(1);
        assertThat(loads).hasValue(1);

        Thread.sleep(120);
        assertThat(cache.get("key", Duration.ofMillis(80), () -> loads.incrementAndGet())).isEqualTo(2);
        assertThat(loads).hasValue(2);
    }

    @Test
    @DisplayName("De-duplicates identical simultaneous requests into one loader invocation")
    void deDuplicatesSimultaneousLoads() throws Exception {
        CricketCacheService cache = new CricketCacheService(100);
        AtomicInteger loads = new AtomicInteger();
        int callers = 8;
        ExecutorService executor = Executors.newFixedThreadPool(callers);
        CountDownLatch ready = new CountDownLatch(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < callers; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return cache.get("shared", Duration.ofSeconds(5), () -> {
                        loads.incrementAndGet();
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return "value";
                    });
                }));
            }
            ready.await();
            start.countDown();

            for (Future<String> future : futures) {
                assertThat(future.get()).isEqualTo("value");
            }
            assertThat(loads).hasValue(1);
        } finally {
            executor.shutdownNow();
        }
    }
}
