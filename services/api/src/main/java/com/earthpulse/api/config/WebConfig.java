package com.earthpulse.api.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Global Web and CORS configuration for EARTHPULSE API.
 *
 * <p>The configured origin list is always merged with the known first-party
 * frontend origins. Production deployments previously failed browser preflights
 * (HTTP 403) whenever {@code CORS_ALLOWED_ORIGINS} omitted the Vercel domain,
 * even though the API itself was healthy. Read-only API data is public and
 * mutation endpoints still require a bearer token, so allowing the project's
 * own Vercel domains (including preview deployments) is safe.</p>
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private static final List<String> FIRST_PARTY_ORIGINS = List.of(
            "http://localhost:3000",
            "http://127.0.0.1:3000",
            "https://earthpulse-amber.vercel.app",
            "https://*.vercel.app"
    );

    private final String[] allowedOrigins;

    public WebConfig(@Value("${earthpulse.cors.allowed-origins:http://localhost:3000}") String configuredOrigins) {
        this.allowedOrigins = mergeOrigins(configuredOrigins);
    }

    /**
     * Merges the operator-supplied origin list with the built-in first-party
     * origins, preserving order and removing duplicates.
     */
    static String[] mergeOrigins(String configuredOrigins) {
        Set<String> merged = new LinkedHashSet<>(FIRST_PARTY_ORIGINS);
        if (configuredOrigins != null) {
            List<String> extra = new ArrayList<>();
            Arrays.stream(configuredOrigins.split(","))
                    .map(String::trim)
                    .filter(origin -> !origin.isEmpty())
                    .forEach(extra::add);
            merged.addAll(extra);
        }
        return merged.toArray(new String[0]);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}
