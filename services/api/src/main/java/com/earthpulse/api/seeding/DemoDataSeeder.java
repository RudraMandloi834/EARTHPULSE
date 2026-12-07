package com.earthpulse.api.seeding;

import com.earthpulse.api.events.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Idempotent seeder for development and testing environments.
 * Strictly controlled by property 'earthpulse.seed-demo-data'.
 * Ensures production deployments never automatically insert simulated records.
 */
@Component
public class DemoDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final EventRepository eventRepository;
    private final boolean seedEnabled;

    public DemoDataSeeder(
            EventRepository eventRepository,
            @Value("${earthpulse.seed-demo-data:false}") boolean seedEnabled
    ) {
        this.eventRepository = eventRepository;
        this.seedEnabled = seedEnabled;
    }

    @Override
    public void run(String... args) {
        if (!seedEnabled) {
            log.info("Demo data seeding is disabled (earthpulse.seed-demo-data=false).");
            return;
        }

        log.info("Checking and seeding simulated demo events into PostGIS database...");

        List<EventEntity> demoFixtures = List.of(
                new EventEntity(
                        "demo-evt-001",
                        "Reykjanes Peninsula Volcanic Fissure",
                        "Simulated fissure eruption with localized lava flows and seismic tremors along the Reykjanes ridge.",
                        EventCategory.DISASTER,
                        EventSeverity.CRITICAL,
                        VeracityTier.CONFIRMED,
                        63.88,
                        -22.44,
                        100.0,
                        Instant.parse("2026-10-31T11:45:00Z"),
                        Instant.parse("2026-10-31T11:40:00Z"),
                        Instant.parse("2026-10-31T11:45:00Z"),
                        "Icelandic Met Office (Simulated Demo)",
                        "https://example.com/demo/reykjanes-fissure",
                        true
                ),
                new EventEntity(
                        "demo-evt-002",
                        "North Atlantic Cyclone 'Aero' Development",
                        "Intensifying oceanic storm system generating 75-knot gale gusts and swell advisory for shipping corridors.",
                        EventCategory.WEATHER,
                        EventSeverity.HIGH,
                        VeracityTier.REPORTED,
                        29.5,
                        -52.4,
                        0.0,
                        Instant.parse("2026-10-31T10:20:00Z"),
                        Instant.parse("2026-10-31T10:15:00Z"),
                        Instant.parse("2026-10-31T10:20:00Z"),
                        "NOAA Ocean Prediction Center (Simulated Demo)",
                        "https://example.com/demo/cyclone-aero",
                        true
                ),
                new EventEntity(
                        "demo-evt-003",
                        "Tokyo Bay Seismic Telemetry Cluster",
                        "Minor Mw 4.6 submarine seismic event recorded off Kanagawa coast. No tsunami hazard detected.",
                        EventCategory.DISASTER,
                        EventSeverity.MEDIUM,
                        VeracityTier.CONFIRMED,
                        35.55,
                        139.75,
                        -15000.0,
                        Instant.parse("2026-10-31T09:12:00Z"),
                        Instant.parse("2026-10-31T09:10:00Z"),
                        Instant.parse("2026-10-31T09:12:00Z"),
                        "JMA Seismological Division (Simulated Demo)",
                        "https://example.com/demo/tokyo-seismic",
                        true
                ),
                new EventEntity(
                        "demo-evt-004",
                        "International Space Station Zenith Pass",
                        "Orbital altitude 418 km, orbital inclination 51.6 degrees. High-definition Earth observation stream active.",
                        EventCategory.SPACE,
                        EventSeverity.LOW,
                        VeracityTier.CONFIRMED,
                        14.8,
                        78.5,
                        418000.0,
                        Instant.parse("2026-10-31T12:00:00Z"),
                        Instant.parse("2026-10-31T11:58:00Z"),
                        Instant.parse("2026-10-31T12:00:00Z"),
                        "NASA / ESA Orbital Telemetry (Simulated Demo)",
                        "https://example.com/demo/iss-pass",
                        true
                ),
                new EventEntity(
                        "demo-evt-005",
                        "Strait of Malacca Maritime Congestion",
                        "Dense container vessel queuing observed near Singapore approaches following heavy monsoonal squall.",
                        EventCategory.TRANSPORT,
                        EventSeverity.MEDIUM,
                        VeracityTier.REPORTED,
                        1.45,
                        102.8,
                        0.0,
                        Instant.parse("2026-10-31T08:30:00Z"),
                        Instant.parse("2026-10-31T08:25:00Z"),
                        Instant.parse("2026-10-31T08:30:00Z"),
                        "Port Authority Telemetry (Simulated Demo)",
                        "https://example.com/demo/malacca-congestion",
                        true
                ),
                new EventEntity(
                        "demo-evt-006",
                        "Trans-Saharan Atmospheric Aerosol Plume",
                        "Extensive mineral dust corridor drifting westward across the Sahel towards the tropical Atlantic.",
                        EventCategory.WEATHER,
                        EventSeverity.LOW,
                        VeracityTier.CONFIRMED,
                        21.2,
                        11.5,
                        3500.0,
                        Instant.parse("2026-10-31T06:00:00Z"),
                        Instant.parse("2026-10-31T05:50:00Z"),
                        Instant.parse("2026-10-31T06:00:00Z"),
                        "Copernicus Atmosphere Monitoring (Simulated Demo)",
                        "https://example.com/demo/saharan-dust",
                        true
                )
        );

        int seededCount = 0;
        for (EventEntity fixture : demoFixtures) {
            if (!eventRepository.existsById(fixture.getId())) {
                eventRepository.save(fixture);
                seededCount++;
            }
        }

        log.info("Demo seeding completed: {} new events seeded, {} already existed.",
                seededCount, demoFixtures.size() - seededCount);
    }
}
