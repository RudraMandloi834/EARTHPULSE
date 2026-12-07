package com.earthpulse.api.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Cloud PostgreSQL URI normalizer for managed platforms (Neon, Render, Railway).
 * Converts postgres:// or postgresql:// connection strings (including optional user:pass@)
 * into clean Spring Datasource properties with TLS sslmode=require for non-local hosts,
 * without touching explicit local JDBC setups or ever logging credentials.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "earthpulseCloudDatabaseUrlNormalization";

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String rawSpringUrl = trimToNull(environment.getProperty("SPRING_DATASOURCE_URL"));
        String rawDatabaseUrl = trimToNull(environment.getProperty("DATABASE_URL"));

        String candidateUrl = rawSpringUrl != null ? rawSpringUrl : rawDatabaseUrl;
        if (candidateUrl == null) {
            return;
        }

        // Only transform URIs that need normalization (postgres://, postgresql://, or jdbc:postgresql:// with embedded userinfo)
        boolean needsSchemeRewrite = candidateUrl.startsWith("postgres://") || candidateUrl.startsWith("postgresql://");
        boolean hasEmbeddedCredentialsInJdbc = candidateUrl.startsWith("jdbc:postgresql://") && candidateUrl.contains("@");
        if (!needsSchemeRewrite && !hasEmbeddedCredentialsInJdbc) {
            return;
        }

        String explicitUser = trimToNull(environment.getProperty("SPRING_DATASOURCE_USERNAME"));
        String explicitPass = trimToNull(environment.getProperty("SPRING_DATASOURCE_PASSWORD"));

        NormalizedDatasourceProps normalized = normalize(candidateUrl, explicitUser, explicitPass);
        if (normalized == null) {
            return;
        }

        Map<String, Object> overrides = new LinkedHashMap<>();
        overrides.put("spring.datasource.url", normalized.jdbcUrl());
        if (explicitUser == null && normalized.username() != null) {
            overrides.put("spring.datasource.username", normalized.username());
        }
        if (explicitPass == null && normalized.password() != null) {
            overrides.put("spring.datasource.password", normalized.password());
        }

        environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, overrides));
    }

    public static NormalizedDatasourceProps normalize(String rawUrl, String explicitUser, String explicitPass) {
        String clean = trimToNull(rawUrl);
        if (clean == null) {
            return null;
        }

        String uriString = clean;
        if (uriString.startsWith("jdbc:postgresql://")) {
            uriString = "postgresql://" + uriString.substring("jdbc:postgresql://".length());
        } else if (uriString.startsWith("postgres://")) {
            uriString = "postgresql://" + uriString.substring("postgres://".length());
        } else if (!uriString.startsWith("postgresql://")) {
            return null;
        }

        URI parsed;
        try {
            parsed = URI.create(uriString);
        } catch (IllegalArgumentException e) {
            return null;
        }

        String host = parsed.getHost();
        if (host == null || host.isBlank() || parsed.getPath() == null || parsed.getPath().equals("/")) {
            return null;
        }

        String user = explicitUser;
        String password = explicitPass;
        String rawUserInfo = parsed.getRawUserInfo();
        if (rawUserInfo != null && !rawUserInfo.isBlank()) {
            int colonIdx = rawUserInfo.indexOf(':');
            String parsedUser = decodeComponent(colonIdx >= 0 ? rawUserInfo.substring(0, colonIdx) : rawUserInfo);
            String parsedPass = colonIdx >= 0 ? decodeComponent(rawUserInfo.substring(colonIdx + 1)) : null;
            if (user == null) {
                user = parsedUser;
            }
            if (password == null) {
                password = parsedPass;
            }
        }

        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(host);
        if (parsed.getPort() > 0) {
            jdbc.append(':').append(parsed.getPort());
        }
        jdbc.append(parsed.getRawPath());

        String query = trimToNull(parsed.getRawQuery());
        boolean isLocalHost = isLocalHost(host);
        boolean hasSslMode = query != null && query.toLowerCase(Locale.ROOT).contains("sslmode=");

        if (query != null) {
            jdbc.append('?').append(query);
            if (!isLocalHost && !hasSslMode) {
                jdbc.append("&sslmode=require");
            }
        } else if (!isLocalHost) {
            jdbc.append("?sslmode=require");
        }

        return new NormalizedDatasourceProps(jdbc.toString(), user, password);
    }

    private static boolean isLocalHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return "localhost".equals(lower) || "127.0.0.1".equals(lower) || "::1".equals(lower) || "postgres".equals(lower);
    }

    private static String decodeComponent(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    private static String trimToNull(String val) {
        if (val == null) return null;
        String trimmed = val.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record NormalizedDatasourceProps(String jdbcUrl, String username, String password) {}
}
