package com.earthpulse.api.cricket.event;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Dedicated, bounded executors for cricket SSE. They are separate from the
 * ingestion/news schedulers so a slow SSE client can never delay news work.
 */
@Configuration
public class CricketSseConfiguration {

    @Bean(name = "cricketSseScheduler", destroyMethod = "shutdown")
    public ScheduledExecutorService cricketSseScheduler() {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "cricket-sse-scheduler");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Bean(name = "cricketSseDispatchExecutor", destroyMethod = "shutdown")
    public ExecutorService cricketSseDispatchExecutor() {
        AtomicInteger sequence = new AtomicInteger();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                2, 4, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(128),
                runnable -> {
                    Thread thread = new Thread(runnable, "cricket-sse-dispatch-" + sequence.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
