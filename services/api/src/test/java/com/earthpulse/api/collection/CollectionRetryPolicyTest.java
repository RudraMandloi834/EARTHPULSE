package com.earthpulse.api.collection;

import com.earthpulse.api.collection.service.CollectionRetryPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionRetryPolicyTest {

    private CollectionRetryPolicy retryPolicy;

    @BeforeEach
    void setUp() {
        retryPolicy = new CollectionRetryPolicy();
    }

    @Test
    @DisplayName("Should parse integer seconds from Retry-After header")
    void testParseRetryAfterSeconds() {
        CollectionRetryPolicy.BackoffCalculation calc = retryPolicy.calculateBackoff(429, 1, "120");

        assertThat(calc.backoffDuration().toSeconds()).isBetween(120L, 126L); // 120 + jitter
        assertThat(calc.backoffUntil()).isAfterOrEqualTo(Instant.now().plusSeconds(119));
        assertThat(calc.isPermanent()).isFalse();
    }

    @Test
    @DisplayName("Should parse HTTP-date from Retry-After header")
    void testParseRetryAfterHttpDate() {
        String rfcDate = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now().plusHours(2));
        CollectionRetryPolicy.BackoffCalculation calc = retryPolicy.calculateBackoff(429, 1, rfcDate);

        assertThat(calc.backoffDuration().toSeconds()).isGreaterThan(7000L);
        assertThat(calc.isPermanent()).isFalse();
    }

    @Test
    @DisplayName("Should apply exponential backoff on consecutive rate-limit encounters")
    void testExponentialBackoffOn429() {
        CollectionRetryPolicy.BackoffCalculation calc1 = retryPolicy.calculateBackoff(429, 1, null);
        CollectionRetryPolicy.BackoffCalculation calc2 = retryPolicy.calculateBackoff(429, 2, null);
        CollectionRetryPolicy.BackoffCalculation calc3 = retryPolicy.calculateBackoff(429, 3, null);

        assertThat(calc1.backoffDuration().toSeconds()).isBetween(120L, 155L); // base 120s + jitter (5-30)
        assertThat(calc2.backoffDuration().toSeconds()).isBetween(240L, 275L); // base 240s + jitter (5-30)
        assertThat(calc3.backoffDuration().toSeconds()).isBetween(360L, 395L); // base 360s + jitter (5-30)
    }

    @Test
    @DisplayName("Should classify HTTP 401 and 403 as permanent policy rejections with 7d backoff")
    void testPermanentRejection() {
        CollectionRetryPolicy.BackoffCalculation calc401 = retryPolicy.calculateBackoff(401, 1, null);
        CollectionRetryPolicy.BackoffCalculation calc403 = retryPolicy.calculateBackoff(403, 1, null);

        assertThat(calc401.isPermanent()).isTrue();
        assertThat(calc401.backoffDuration().toDays()).isEqualTo(7L);
        assertThat(calc403.isPermanent()).isTrue();
        assertThat(calc403.backoffDuration().toDays()).isEqualTo(7L);
    }

    @Test
    @DisplayName("Should apply bounded backoff for HTTP 5xx server errors")
    void testServerErrorBackoff() {
        CollectionRetryPolicy.BackoffCalculation calc = retryPolicy.calculateBackoff(503, 2, null);

        assertThat(calc.isPermanent()).isFalse();
        assertThat(calc.backoffDuration().toSeconds()).isBetween(240L, 310L); // 60 * 4 = 240s + jitter
    }
}
