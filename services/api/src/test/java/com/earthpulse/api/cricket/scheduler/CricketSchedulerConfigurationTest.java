package com.earthpulse.api.cricket.scheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import static org.assertj.core.api.Assertions.assertThat;

class CricketSchedulerConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CricketSchedulerConfiguration.class);

    @Test
    @DisplayName("No scheduler bean exists unless earthpulse.cricket.scheduler.enabled=true")
    void schedulerDisabledByDefault() {
        runner.run(context -> assertThat(context)
                .doesNotHaveBean("cricketSchedulerTaskScheduler"));
    }

    @Test
    @DisplayName("An explicit true value creates the bounded cricket scheduler")
    void schedulerEnabledExplicitly() {
        runner.withPropertyValues("earthpulse.cricket.scheduler.enabled=true")
                .run(context -> {
                    assertThat(context).hasBean("cricketSchedulerTaskScheduler");
                    ThreadPoolTaskScheduler scheduler =
                            context.getBean("cricketSchedulerTaskScheduler", ThreadPoolTaskScheduler.class);
                    assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(1);
                });
    }

    @Test
    @DisplayName("A false value keeps the scheduler disabled even in full test config")
    void schedulerDisabledExplicitly() {
        runner.withPropertyValues("earthpulse.cricket.scheduler.enabled=false")
                .run(context -> assertThat(context)
                        .doesNotHaveBean("cricketSchedulerTaskScheduler"));
    }

    @Test
    @DisplayName("Test application.properties keeps scheduler off even when CRICKET_SCHEDULER_ENABLED=true in env")
    void testConfigIsolatesSchedulerFromEnvFlag() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("CRICKET_SCHEDULER_ENABLED=true")
                .run(context -> assertThat(context)
                        .doesNotHaveBean("cricketSchedulerTaskScheduler"));
    }

    @Test
    @DisplayName("Default scheduler properties are disabled with the documented bounded cadence")
    void defaultPropertiesAreDisabledWithDocumentedCadence() {
        CricketSchedulerProperties properties = new CricketSchedulerProperties();
        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.getTickMs()).isEqualTo(30_000L);
        assertThat(properties.getLive()).hasSeconds(60);
        assertThat(properties.getLivePriority()).hasSeconds(30);
        assertThat(properties.getStartingSoon()).hasSeconds(300);
        assertThat(properties.getUpcomingWithin24h()).hasSeconds(1_800);
        assertThat(properties.getUpcomingFar()).hasHours(12);
        assertThat(properties.getCompletedRefresh()).hasHours(1);
    }
}
