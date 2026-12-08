package com.earthpulse.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for administrative API key authentication.
 * <p>
 * The admin API key is supplied via the {@code EARTHPULSE_ADMIN_API_KEY} environment variable
 * and is required to authenticate mutation (POST/PUT/PATCH/DELETE) requests against
 * {@code /api/v1/**} endpoints. It is never exposed to the frontend and must not be prefixed
 * with {@code NEXT_PUBLIC_*}.
 * <p>
 * When the key is absent, the application fails to start unless the active environment is
 * development-like and {@code earthpulse.admin.allow-unauthenticated-dev} is explicitly
 * enabled. The {@code prod} profile always requires a key.
 */
@Component
@ConfigurationProperties(prefix = "earthpulse.admin")
public class AdminAuthProperties {

    /**
     * Bearer token required for mutating API endpoints. Required whenever the {@code prod}
     * profile is active; a blank value is only tolerated in development with
     * {@link #allowUnauthenticatedDev} explicitly enabled.
     */
    private String apiKey;

    /**
     * Explicit development-only opt-in that permits protected mutation endpoints to run
     * without a bearer token when {@link #apiKey} is blank. Ignored in the {@code prod}
     * profile, where a missing key always fails startup. Defaults to {@code false}.
     */
    private boolean allowUnauthenticatedDev;

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public boolean isAllowUnauthenticatedDev() {
        return allowUnauthenticatedDev;
    }

    public void setAllowUnauthenticatedDev(boolean allowUnauthenticatedDev) {
        this.allowUnauthenticatedDev = allowUnauthenticatedDev;
    }
}
