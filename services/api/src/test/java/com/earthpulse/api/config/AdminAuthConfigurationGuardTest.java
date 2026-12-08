package com.earthpulse.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies fail-closed admin authentication startup behaviour without booting the full
 * application context (which would require a database).
 */
class AdminAuthConfigurationGuardTest {

    private final AdminAuthProperties properties = new AdminAuthProperties();
    private final MockEnvironment environment = new MockEnvironment();

    private AdminAuthConfigurationGuard guard() {
        return new AdminAuthConfigurationGuard(properties, environment);
    }

    @Test
    @DisplayName("prod profile with a blank admin key refuses to start")
    void prodWithBlankKeyFailsStartup() {
        environment.setActiveProfiles(AdminAuthConfigurationGuard.PRODUCTION_PROFILE);
        properties.setApiKey("");

        assertThatThrownBy(() -> guard().validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EARTHPULSE_ADMIN_API_KEY");
    }

    @Test
    @DisplayName("prod profile with a null admin key refuses to start")
    void prodWithNullKeyFailsStartup() {
        environment.setActiveProfiles(AdminAuthConfigurationGuard.PRODUCTION_PROFILE);
        properties.setApiKey(null);

        assertThatThrownBy(() -> guard().validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("prod profile with a whitespace admin key refuses to start")
    void prodWithWhitespaceKeyFailsStartup() {
        environment.setActiveProfiles(AdminAuthConfigurationGuard.PRODUCTION_PROFILE);
        properties.setApiKey("   ");

        assertThatThrownBy(() -> guard().validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("prod profile with a configured admin key starts normally")
    void prodWithConfiguredKeyStarts() {
        environment.setActiveProfiles(AdminAuthConfigurationGuard.PRODUCTION_PROFILE);
        properties.setApiKey("prod-admin-key");

        assertThatCode(() -> guard().validate()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("dev opt-in is ignored in prod: missing key still refuses to start")
    void prodIgnoresDevelopmentOptIn() {
        environment.setActiveProfiles(AdminAuthConfigurationGuard.PRODUCTION_PROFILE);
        properties.setApiKey("");
        properties.setAllowUnauthenticatedDev(true);

        assertThatThrownBy(() -> guard().validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("development without explicit opt-in refuses to start with a blank key")
    void devWithoutOptInFailsStartup() {
        properties.setApiKey("");
        properties.setAllowUnauthenticatedDev(false);

        assertThatThrownBy(() -> guard().validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EARTHPULSE_ADMIN_ALLOW_UNAUTHENTICATED_DEV");
    }

    @Test
    @DisplayName("development with explicit opt-in starts without a key")
    void devWithOptInStartsWithoutKey() {
        properties.setApiKey("");
        properties.setAllowUnauthenticatedDev(true);

        assertThatCode(() -> guard().validate()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("development with a configured key starts normally")
    void devWithConfiguredKeyStarts() {
        properties.setApiKey("dev-admin-key");
        properties.setAllowUnauthenticatedDev(false);

        assertThatCode(() -> guard().validate()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("allow-unauthenticated-dev defaults to false")
    void developmentOptInDefaultsToFalse() {
        assertThat(properties.isAllowUnauthenticatedDev()).isFalse();
    }
}
