package com.earthpulse.api.collection;

import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.service.CollectionCoordinator;
import com.earthpulse.api.processing.ProcessingProperties;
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
 * Boots the independent collection engine according to configured execution mode.
 * - NONE: Normal Web API mode.
 * - SCHEDULED: Runs a single collection batch (and optionally drains article processing) and exits cleanly.
 * - CONTINUOUS: Spawns a continuous worker thread (Render Background Worker / daemon).
 */
@Component
public class CollectionRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CollectionRunner.class);

    private final CollectionProperties properties;
    private final CollectionCoordinator coordinator;
    private final ApplicationContext applicationContext;
    private final Environment environment;
    private final ProcessingCoordinator processingCoordinator;
    private final ProcessingProperties processingProperties;

    public CollectionRunner(
            CollectionProperties properties,
            CollectionCoordinator coordinator,
            ApplicationContext applicationContext,
            Environment environment
    ) {
        this(properties, coordinator, applicationContext, environment, null, null);
    }

    @Autowired
    public CollectionRunner(
            CollectionProperties properties,
            CollectionCoordinator coordinator,
            ApplicationContext applicationContext,
            Environment environment,
            @Autowired(required = false) ProcessingCoordinator processingCoordinator,
            @Autowired(required = false) ProcessingProperties processingProperties
    ) {
        this.properties = properties;
        this.coordinator = coordinator;
        this.applicationContext = applicationContext;
        this.environment = environment;
        this.processingCoordinator = processingCoordinator;
        this.processingProperties = processingProperties;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        CollectionExecutionMode mode = properties.getMode();

        if (mode == CollectionExecutionMode.SCHEDULED) {
            log.info("Starting EarthPulse News Collection Engine in SCHEDULED mode...");
            coordinator.runScheduledBatch(properties.getBatchSize(), properties.getMaxExecutionDurationSeconds());

            if (properties.isRunProcessingAfterCollection() && processingCoordinator != null) {
                log.info("Scheduled collection finished; running automatic article processing drain...");
                int batch = (processingProperties != null) ? processingProperties.getBatchSize() : 50;
                int maxSec = (processingProperties != null) ? processingProperties.getMaxExecutionDurationSeconds() : 180;
                processingCoordinator.drainAllDueBatches(batch, maxSec, 10);
            }

            if (!isTestProfileActive()) {
                log.info("Scheduled news collection lifecycle finished. Exiting process cleanly.");
                int exitCode = SpringApplication.exit(applicationContext, () -> 0);
                System.exit(exitCode);
            }
        } else if (mode == CollectionExecutionMode.CONTINUOUS) {
            log.info("Starting EarthPulse News Collection Engine in CONTINUOUS worker mode...");
            Thread workerThread = new Thread(coordinator::runContinuousLoop, "collection-worker-thread");
            workerThread.setDaemon(true);
            workerThread.start();
        } else {
            log.info("EarthPulse News Collection Engine is inactive (mode: NONE). Web API mode active.");
        }
    }

    private boolean isTestProfileActive() {
        return Arrays.asList(environment.getActiveProfiles()).contains("test")
                || Boolean.getBoolean("earthpulse.test")
                || System.getProperty("org.springframework.test.context.SpringBootTestContextBootstrapper") != null;
    }
}
