package com.earthpulse.api.ingestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Scheduled background polling runner for registered ingestion adapters.
 * Fully controllable via configuration properties:
 * - earthpulse.ingestion.scheduler.enabled (default: true)
 * - earthpulse.ingestion.enabled (global master switch)
 * - earthpulse.ingestion.<source>.enabled
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "earthpulse.ingestion.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class IngestionScheduler {

    private static final Logger log = LoggerFactory.getLogger(IngestionScheduler.class);

    private final IngestionService ingestionService;
    private final IngestionProperties properties;

    public IngestionScheduler(IngestionService ingestionService, IngestionProperties properties) {
        this.ingestionService = ingestionService;
        this.properties = properties;
    }

    /**
     * Polls USGS earthquake feed periodically.
     * Default initial delay: 10s, fixed delay: 300s (5 min).
     */
    @Scheduled(
            fixedDelayString = "${earthpulse.ingestion.usgs.poll-interval-ms:300000}",
            initialDelayString = "${earthpulse.ingestion.usgs.initial-delay-ms:10000}"
    )
    public void scheduleUsgsPolling() {
        if (!properties.isEnabled() || !properties.getUsgs().isEnabled()) {
            return;
        }
        log.debug("Starting scheduled polling for USGS earthquake feed...");
        try {
            ingestionService.ingestFromSource(UsgsEarthquakeAdapter.SOURCE_ID);
        } catch (Exception e) {
            log.error("Scheduled polling failed for USGS: {}", e.getMessage());
        }
    }

    /**
     * Polls GDACS disaster alert feed periodically.
     * Default initial delay: 15s, fixed delay: 600s (10 min).
     */
    @Scheduled(
            fixedDelayString = "${earthpulse.ingestion.gdacs.poll-interval-ms:600000}",
            initialDelayString = "${earthpulse.ingestion.gdacs.initial-delay-ms:15000}"
    )
    public void scheduleGdacsPolling() {
        if (!properties.isEnabled() || !properties.getGdacs().isEnabled()) {
            return;
        }
        log.debug("Starting scheduled polling for GDACS disaster feed...");
        try {
            ingestionService.ingestFromSource(GdacsDisasterAdapter.SOURCE_ID);
        } catch (Exception e) {
            log.error("Scheduled polling failed for GDACS: {}", e.getMessage());
        }
    }

    /**
     * Polls NASA EONET natural event feed periodically.
     * Default initial delay: 20s, fixed delay: 900s (15 min).
     */
    @Scheduled(
            fixedDelayString = "${earthpulse.ingestion.nasa-eonet.poll-interval-ms:900000}",
            initialDelayString = "${earthpulse.ingestion.nasa-eonet.initial-delay-ms:20000}"
    )
    public void scheduleNasaEonetPolling() {
        if (!properties.isEnabled() || !properties.getNasaEonet().isEnabled()) {
            return;
        }
        log.debug("Starting scheduled polling for NASA EONET feed...");
        try {
            ingestionService.ingestFromSource(NasaEonetAdapter.SOURCE_ID);
        } catch (Exception e) {
            log.error("Scheduled polling failed for NASA EONET: {}", e.getMessage());
        }
    }

    /**
     * Polls NOAA SWPC space weather alert feed periodically.
     * Default initial delay: 25s, fixed delay: 300s (5 min).
     */
    @Scheduled(
            fixedDelayString = "${earthpulse.ingestion.noaa-swpc.poll-interval-ms:300000}",
            initialDelayString = "${earthpulse.ingestion.noaa-swpc.initial-delay-ms:25000}"
    )
    public void scheduleNoaaSwpcPolling() {
        if (!properties.isEnabled() || !properties.getNoaaSwpc().isEnabled()) {
            return;
        }
        log.debug("Starting scheduled polling for NOAA SWPC feed...");
        try {
            ingestionService.ingestFromSource(NoaaSwpcAdapter.SOURCE_ID);
        } catch (Exception e) {
            log.error("Scheduled polling failed for NOAA SWPC: {}", e.getMessage());
        }
    }

    /**
     * Polls NOAA NWS active weather alert feed periodically.
     * Default initial delay: 30s, fixed delay: 600s (10 min).
     */
    @Scheduled(
            fixedDelayString = "${earthpulse.ingestion.noaa-nws.poll-interval-ms:600000}",
            initialDelayString = "${earthpulse.ingestion.noaa-nws.initial-delay-ms:30000}"
    )
    public void scheduleNoaaNwsPolling() {
        if (!properties.isEnabled() || !properties.getNoaaNws().isEnabled()) {
            return;
        }
        log.debug("Starting scheduled polling for NOAA NWS feed...");
        try {
            ingestionService.ingestFromSource(NoaaNwsAdapter.SOURCE_ID);
        } catch (Exception e) {
            log.error("Scheduled polling failed for NOAA NWS: {}", e.getMessage());
        }
    }
}
