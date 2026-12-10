package com.earthpulse.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseUrlEnvironmentPostProcessorTest {

    private final DatabaseUrlEnvironmentPostProcessor processor = new DatabaseUrlEnvironmentPostProcessor();

    @Test
    @DisplayName("Normalizes Neon DATABASE_URL into clean JDBC URL with sslmode=require and extracted credentials")
    void normalizesNeonPostgresqlUrlWithoutEmbeddedCredentialsInJdbc() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgresql://earth_user:p%40ssword%21@ep-cool-rain-12345.us-east-2.aws.neon.tech/earthpulse?channel_binding=require");

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://ep-cool-rain-12345.us-east-2.aws.neon.tech/earthpulse?channel_binding=require&sslmode=require");
        assertThat(env.getProperty("spring.datasource.username")).isEqualTo("earth_user");
        assertThat(env.getProperty("spring.datasource.password")).isEqualTo("p@ssword!");
    }

    @Test
    @DisplayName("Normalizes postgres:// scheme while preserving explicit sslmode and explicit credential overrides")
    void preservesSslModeAndExplicitCredentials() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgres://url_user:url_pass@db.example.com:5432/earthpulse?sslmode=verify-full")
                .withProperty("SPRING_DATASOURCE_USERNAME", "override_user")
                .withProperty("SPRING_DATASOURCE_PASSWORD", "override_pass");

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://db.example.com:5432/earthpulse?sslmode=verify-full");
        assertThat(env.getProperty("spring.datasource.username")).isNull();
        assertThat(env.getProperty("spring.datasource.password")).isNull();
    }

    @Test
    @DisplayName("Does not force sslmode=require on localhost Docker PostgreSQL URLs")
    void keepsLocalPostgresWithoutSslModeOverride() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("SPRING_DATASOURCE_URL", "jdbc:postgresql://127.0.0.1:5433/earthpulse");

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getPropertySources().contains(DatabaseUrlEnvironmentPostProcessor.PROPERTY_SOURCE_NAME)).isFalse();
        assertThat(env.getProperty("spring.datasource.url")).isNull();
        assertThat(DatabaseUrlEnvironmentPostProcessor.normalize("jdbc:postgresql://127.0.0.1:5433/earthpulse", null, null))
                .satisfies(props -> {
                    assertThat(props.jdbcUrl()).isEqualTo("jdbc:postgresql://127.0.0.1:5433/earthpulse");
                    assertThat(props.username()).isNull();
                });
    }

    @Test
    @DisplayName("Normalizes Aiven PostgreSQL URI with custom port and enforces sslmode=require")
    void normalizesAivenPostgresqlUrlWithCustomPort() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgres://avnadmin:aiven%21pass@pg-4946392-demo.a.aivencloud.com:24680/defaultdb");

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://pg-4946392-demo.a.aivencloud.com:24680/defaultdb?sslmode=require");
        assertThat(env.getProperty("spring.datasource.username")).isEqualTo("avnadmin");
        assertThat(env.getProperty("spring.datasource.password")).isEqualTo("aiven!pass");
    }
}
