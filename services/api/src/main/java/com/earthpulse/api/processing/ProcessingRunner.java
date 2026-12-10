package com.earthpulse.api.processing;

import com.earthpulse.api.processing.model.ProcessingExecutionMode;
import com.earthpulse.api.processing.service.ProcessingCoordinator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Boots the independent news processing engine according to configured execution mode.
 * - NONE: Normal Web API mode (processing triggered via REST endpoint).
 * - SCHEDULED: Runs a single bounded processing batch and exits cleanly (GitHub Actions / standalone cron).
 * - CONTINUOUS: Spawns continuous processing worker thread (Render Background Worker / daemon).
 */
@Component
public class ProcessingRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProcessingRunner.class);

    private final ProcessingProperties properties;
    private final ProcessingCoordinator coordinator;
    private final ApplicationContext applicationContext;
    private final Environment environment;

    public ProcessingRunner(
            ProcessingProperties properties,
            ProcessingCoordinator coordinator,
            ApplicationContext applicationContext
    ) {
        this(properties, coordinator, applicationContext, null);
    }

    @Autowired
    public ProcessingRunner(
            ProcessingProperties properties,
            ProcessingCoordinator coordinator,
            ApplicationContext applicationContext,
            @Autowired(required = false) Environment environment
    ) {
        this.properties = properties;
        this.coordinator = coordinator;
        this.applicationContext = applicationContext;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        ProcessingExecutionMode mode = properties.getMode();

        if (mode == ProcessingExecutionMode.SCHEDULED) {
            log.info("Starting EarthPulse News Processing Pipeline in SCHEDULED mode...");
            long startMs = System.currentTimeMillis();
            int exitStatus = 0;
            try {
                int totalProcessed = coordinator.drainAllDueBatches(
                        properties.getBatchSize(),
                        properties.getMaxExecutionDurationSeconds(),
                        10
                );
                long durationMs = System.currentTimeMillis() - startMs;
                log.info("Scheduled news processing drain completed in {}ms (totalProcessed={}).",
                        durationMs, totalProcessed);
            } catch (Exception e) {
                long durationMs = System.currentTimeMillis() - startMs;
                log.error("Fatal error during scheduled news processing batch after {}ms: {}",
                        durationMs, e.getMessage(), e);
                exitStatus = 1;
            }
            if (!isTestProfileActive()) {
                final int finalExit = exitStatus;
                int exitCode = SpringApplication.exit(applicationContext, () -> finalExit);
                System.exit(exitCode);
            }
        } else if (mode == ProcessingExecutionMode.CONTINUOUS) {
            log.info("Starting EarthPulse News Processing Pipeline in CONTINUOUS worker mode...");
            coordinator.startContinuousWorker();
        } else {
            log.info("EarthPulse News Processing Pipeline initialized in NONE mode (API triggered).");
        }
    }

    private boolean isTestProfileActive() {
        return (environment != null && Arrays.asList(environment.getActiveProfiles()).contains("test"))
                || Boolean.getBoolean("earthpulse.test")
                || System.getProperty("org.springframework.test.context.SpringBootTestContextBootstrapper") != null;
    }
}
