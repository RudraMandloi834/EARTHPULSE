package com.earthpulse.api.cricket.model;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Shared time-zone contract for cricket match timestamps.
 *
 * <p>Scheduled and observed match timestamps are stored and served as UTC
 * instants (offset zero). The platform display timezone is explicit and
 * carried on every match payload so clients never rely on an implicit browser
 * locale when labelling cricket times. A venue timezone is only ever echoed
 * when a trusted provider supplies a valid IANA zone; it is never inferred
 * from the venue name or city.</p>
 */
public final class CricketTimeContract {

    public static final String DISPLAY_TIMEZONE = "Asia/Kolkata";
    public static final String DISPLAY_TIMEZONE_LABEL = "IST";
    public static final ZoneId DISPLAY_ZONE = ZoneId.of(DISPLAY_TIMEZONE);

    private CricketTimeContract() {
    }

    /** Normalizes a timestamp to an explicit UTC offset without changing the instant. */
    public static OffsetDateTime normalizeUtc(OffsetDateTime value) {
        return value == null ? null : value.withOffsetSameInstant(ZoneOffset.UTC);
    }

    /**
     * Parses an ISO offset/instant timestamp string into an explicit UTC
     * {@link OffsetDateTime}. Returns null for missing or malformed input.
     */
    public static OffsetDateTime parseOffsetDateTimeUtc(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return normalizeUtc(OffsetDateTime.parse(value.trim()));
        } catch (Exception ignored) {
            try {
                return java.time.Instant.parse(value.trim()).atOffset(ZoneOffset.UTC);
            } catch (Exception ignoredAgain) {
                return null;
            }
        }
    }

    /** Returns a canonical IANA display zone id, falling back to the platform default. */
    public static String normalizeDisplayTimezone(String value) {
        String zone = normalizeVenueTimezone(value);
        return zone == null ? DISPLAY_TIMEZONE : zone;
    }

    /** Returns a non-blank zone label, defaulting to IST for the platform display zone. */
    public static String normalizeDisplayTimezoneLabel(String timeZone, String label) {
        if (label != null && !label.isBlank()) {
            return label.trim();
        }
        return DISPLAY_TIMEZONE.equals(normalizeDisplayTimezone(timeZone))
                ? DISPLAY_TIMEZONE_LABEL
                : normalizeDisplayTimezone(timeZone);
    }

    /**
     * Returns a canonical IANA zone id when the supplied value is a valid zone,
     * otherwise null. Never guesses a zone from a venue name.
     */
    public static String normalizeVenueTimezone(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return ZoneId.of(trimmed).getId();
        } catch (DateTimeException ignored) {
            return null;
        }
    }
}
