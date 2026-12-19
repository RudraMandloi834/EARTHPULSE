package com.earthpulse.api.cricket.scheduler;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Dedicated single-thread scheduler for cricket refreshes. It is created only
 * when {@code earthpulse.cricket.scheduler.enabled=true} (mapped from
 * {@code CRICKET_SCHEDULER_ENABLED} in {@code application.yml}); the default
 * is disabled, and test properties keep it off unless a test opts in.
 */
@Configuration
@ConditionalOnProperty(name = "earthpulse.cricket.scheduler.enabled", havingValue = "true",
        matchIfMissing = false)
public class CricketSchedulerConfiguration {

    @Bean(name = "cricketSchedulerTaskScheduler")
    public ThreadPoolTaskScheduler cricketSchedulerTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("cricket-scheduler-");
        scheduler.setDaemon(true);
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        scheduler.setRemoveOnCancelPolicy(true);
        scheduler.initialize();
        return scheduler;
    }
}
