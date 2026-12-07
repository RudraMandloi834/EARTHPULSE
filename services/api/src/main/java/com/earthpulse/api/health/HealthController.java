package com.earthpulse.api.health;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Health & readiness check controller for EARTHPULSE API.
 * Provides fast liveness (/api/v1/health) and DB-verified readiness (/api/v1/health/ready).
 */
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final String serviceName;
    private final String appVersion;
    private final String environment;
    private final JdbcTemplate jdbcTemplate;

    public HealthController(
            @Value("${spring.application.name:earthpulse-api}") String serviceName,
            @Value("${earthpulse.version:0.1.0-SNAPSHOT}") String appVersion,
            @Value("${earthpulse.environment:dev}") String environment,
            @Autowired(required = false) JdbcTemplate jdbcTemplate
    ) {
        this.serviceName = serviceName;
        this.appVersion = appVersion;
        this.environment = environment;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> getHealth() {
        HealthResponse response = new HealthResponse(
                "UP",
                Instant.now(),
                serviceName,
                appVersion,
                environment
        );
        return ResponseEntity.ok(response);
    }

    @GetMapping("/ready")
    public ResponseEntity<Map<String, Object>> getReadiness() {
        boolean dbReady = true;
        if (jdbcTemplate != null) {
            try {
                Integer probe = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
                dbReady = probe != null && probe == 1;
            } catch (Exception e) {
                dbReady = false;
            }
        }
        Map<String, Object> body = Map.of(
                "status", dbReady ? "READY" : "NOT_READY",
                "database", dbReady ? "UP" : "DOWN",
                "service", serviceName,
                "version", appVersion,
                "environment", environment,
                "timestamp", Instant.now().toString()
        );
        return ResponseEntity.status(dbReady ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
}
