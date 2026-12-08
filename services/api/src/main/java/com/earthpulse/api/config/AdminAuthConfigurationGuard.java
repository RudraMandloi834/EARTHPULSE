package com.earthpulse.api.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Fails application startup when the administrative API key is missing in an environment
 * that must enforce authentication.
 * <p>
 * The project marks production with the Spring {@code prod} profile
 * ({@code SPRING_PROFILES_ACTIVE=prod}, see {@code application-prod.yml}). A blank
 * {@code EARTHPULSE_ADMIN_API_KEY} therefore aborts startup under {@code prod}, which keeps
 * protected mutation endpoints from ever being served unauthenticated in production.
 * <p>
 * Local development may run without a key, but only when the explicit
 * {@code earthpulse.admin.allow-unauthenticated-dev} opt-in is enabled. In every other
 * non-production environment a missing key also fails startup so misconfiguration is caught
 * early rather than silently leaving mutations open.
 */
@Component
public class AdminAuthConfigurationGuard {

    static final String PRODUCTION_PROFILE = "prod";

    private static final Logger log = LoggerFactory.getLogger(AdminAuthConfigurationGuard.class);

    private final AdminAuthProperties adminAuthProperties;
    private final Environment environment;

    public AdminAuthConfigurationGuard(AdminAuthProperties adminAuthProperties, Environment environment) {
        this.adminAuthProperties = adminAuthProperties;
        this.environment = environment;
    }

    @PostConstruct
    void validate() {
        String key = adminAuthProperties.getApiKey();
        boolean keyConfigured = key != null && !key.isBlank();

        if (keyConfigured) {
            return;
        }

        if (environment.acceptsProfiles(Profiles.of(PRODUCTION_PROFILE))) {
            throw new IllegalStateException(
                    "EARTHPULSE_ADMIN_API_KEY must be set when the 'prod' profile is active. "
                            + "Refusing to start with unauthenticated mutation endpoints.");
        }

        if (adminAuthProperties.isAllowUnauthenticatedDev()) {
            log.warn("EARTHPULSE_ADMIN_API_KEY is not set. Protected mutation endpoints are "
                    + "UNAUTHENTICATED because earthpulse.admin.allow-unauthenticated-dev=true. "
                    + "This is for local development only.");
            return;
        }

        throw new IllegalStateException(
                "EARTHPULSE_ADMIN_API_KEY is not set. Configure it, or explicitly opt into "
                        + "unauthenticated local development with "
                        + "EARTHPULSE_ADMIN_ALLOW_UNAUTHENTICATED_DEV=true.");
    }
}
