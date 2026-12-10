package com.earthpulse.api.ingestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * One-shot ingestion runner used by scheduled CLI jobs (GitHub Actions).
 *
 * The public Render free tier cannot be relied on to keep a long-lived JVM awake
 * for @Scheduled polling. This runner lets the same collection workflow ingest
 * global hazard events (USGS, GDACS, NASA EONET, NOAA SWPC/NWS) in a bounded
 * process, so the production events table stays populated with real data.
 *
 * Disabled by default; enabled explicitly with
 * earthpulse.ingestion.run-on-startup=true.
 */
@Component
@ConditionalOnProperty(name = "earthpulse.ingestion.run-on-startup", havingValue = "true")
public class IngestionRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestionRunner.class);

    private final IngestionService ingestionService;
    private final IngestionProperties properties;
    private final ApplicationContext applicationContext;
    private final Environment environment;

    public IngestionRunner(
            IngestionService ingestionService,
            IngestionProperties properties,
            ApplicationContext applicationContext,
            Environment environment
    ) {
        this.ingestionService = ingestionService;
        this.properties = properties;
        this.applicationContext = applicationContext;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        int exitCode = 0;

        if (!properties.isEnabled()) {
            log.info("Global event ingestion is disabled (earthpulse.ingestion.enabled=false).");
        } else {
            long startNs = System.nanoTime();
            log.info("Starting one-shot global event ingestion run...");
            List<IngestionService.IngestionResult> results = ingestionService.ingestAll();
            long totalDurationMs = (System.nanoTime() - startNs) / 1_000_000L;
            exitCode = evaluateExitCode(results, totalDurationMs);
        }

        if (!isTestProfileActive()) {
            log.info("One-shot ingestion lifecycle finished. Exiting process cleanly.");
            int status = exitCode;
            System.exit(SpringApplication.exit(applicationContext, () -> status));
        }
    }

    int evaluateExitCode(List<IngestionService.IngestionResult> results, long totalDurationMs) {
        int succeeded = 0;
        int partial = 0;
        int failed = 0;
        int skippedOverlapping = 0;
        int fetchedEvents = 0;
        int newEvents = 0;
        int updatedEvents = 0;
        int skippedEvents = 0;
        int failedEvents = 0;
        int totalRetries = 0;
        int totalTimeouts = 0;
        int totalDbFailures = 0;
        for (IngestionService.IngestionResult result : results) {
            if ("SUCCESS".equalsIgnoreCase(result.status())) {
                succeeded++;
            } else if ("PARTIAL_SUCCESS".equalsIgnoreCase(result.status())) {
                partial++;
            } else if ("SKIPPED_OVERLAPPING".equalsIgnoreCase(result.status())) {
                skippedOverlapping++;
            } else {
                failed++;
            }
            fetchedEvents += result.fetchedEventsCount();
            newEvents += result.newEventsCount();
            updatedEvents += result.updatedEventsCount();
            skippedEvents += result.skippedEventsCount();
            failedEvents += result.failedEventsCount();
            totalRetries += result.retryCount();
            totalTimeouts += result.timeoutCount();
            totalDbFailures += result.dbConnectionFailures();
        }

        String detail = results.stream()
                .map(r -> "%s=%s(fetched=%d,new=%d,updated=%d,skipped=%d,failed=%d,fetchMs=%d,dbMs=%d,retries=%d,timeouts=%d,dbErr=%d)"
                        .formatted(
                                r.sourceId(),
                                r.status(),
                                r.fetchedEventsCount(),
                                r.newEventsCount(),
                                r.updatedEventsCount(),
                                r.skippedEventsCount(),
                                r.failedEventsCount(),
                                r.fetchDurationMs(),
                                r.dbDurationMs(),
                                r.retryCount(),
                                r.timeoutCount(),
                                r.dbConnectionFailures()
                        ))
                .collect(Collectors.joining(", "));

        log.info("Global event ingestion finished in {}ms: sourcesOk={}, sourcesPartial={}, sourcesSkipped={}, sourcesFailed={}, fetched={}, new={}, updated={}, skipped={}, failed={}, retries={}, timeouts={}, dbConnFailures={}. {}",
                totalDurationMs, succeeded, partial, skippedOverlapping, failed, fetchedEvents, newEvents, updatedEvents, skippedEvents, failedEvents,
                totalRetries, totalTimeouts, totalDbFailures, detail);

        if (partial > 0) {
            log.warn("One-shot ingestion finished with PARTIAL_SUCCESS on {} source(s); failedRecords={}, dbConnFailures={}.",
                    partial, failedEvents, totalDbFailures);
        }

        boolean anyHandledData = (newEvents + updatedEvents + skippedEvents) > 0;
        if (succeeded == 0 && (partial == 0 || !anyHandledData) && skippedOverlapping == 0) {
            log.error("No ingestion adapter succeeded; failing the scheduled job for visibility.");
            return 1;
        }
        return 0;
    }

    private boolean isTestProfileActive() {
        return Arrays.asList(environment.getActiveProfiles()).contains("test")
                || Boolean.getBoolean("earthpulse.test")
                || System.getProperty("org.springframework.test.context.SpringBootTestContextBootstrapper") != null;
    }
}
