package com.earthpulse.api.health;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Safe service index for the backend root path.
 *
 * A bare Spring Boot service without a root mapping used to bubble a
 * NoResourceFoundException into the generic 500 handler, which made the
 * public Render URL look unhealthy. This endpoint returns non-sensitive
 * service metadata only, so uptime monitors and operators get a truthful
 * 200 response without exposing configuration or credentials.
 */
@RestController
public class RootController {

    private final String serviceName;
    private final String appVersion;
    private final String environment;

    public RootController(
            @Value("${spring.application.name:earthpulse-api}") String serviceName,
            @Value("${earthpulse.version:0.1.0-SNAPSHOT}") String appVersion,
            @Value("${earthpulse.environment:dev}") String environment
    ) {
        this.serviceName = serviceName;
        this.appVersion = appVersion;
        this.environment = environment;
    }

    @GetMapping("/")
    public ResponseEntity<Map<String, Object>> getServiceIndex() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("service", serviceName);
        body.put("version", appVersion);
        body.put("environment", environment);
        body.put("timestamp", Instant.now().toString());
        body.put("health", "/api/v1/health");
        body.put("readiness", "/api/v1/health/ready");
        body.put("api", "/api/v1");
        return ResponseEntity.ok(body);
    }
}
