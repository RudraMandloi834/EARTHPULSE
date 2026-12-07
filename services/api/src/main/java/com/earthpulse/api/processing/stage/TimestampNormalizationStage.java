package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.processing.dto.TimestampNormalizationDto;
import com.earthpulse.api.processing.model.TimestampConfidence;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import java.util.Locale;

/**
 * Stage A: Timestamp Normalization Engine.
 * Normalizes publication and collection timestamps to UTC, handles timezone-less and lenient
 * date representations safely, and flags missing or anomalous timestamps without ever inventing dates.
 */
@Component
public class TimestampNormalizationStage {

    private static final Logger log = LoggerFactory.getLogger(TimestampNormalizationStage.class);
    private final ObjectMapper objectMapper;

    private static final List<DateTimeFormatter> LENIENT_FORMATTERS = List.of(
            DateTimeFormatter.RFC_1123_DATE_TIME,
            DateTimeFormatter.ISO_INSTANT,
            DateTimeFormatter.ISO_OFFSET_DATE_TIME,
            DateTimeFormatter.ISO_ZONED_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC),
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH).withZone(ZoneOffset.UTC)
    );

    public TimestampNormalizationStage(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Normalizes the timestamp for a collected article into UTC.
     */
    public TimestampNormalizationDto normalize(CollectedArticleEntity article) {
        Instant now = Instant.now();

        // 1. Direct explicit timestamp preserved from feed
        if (article.getPublishedAt() != null) {
            Instant pubInstant = article.getPublishedAt();
            String flag = checkAnomalies(pubInstant, now);
            if ("FUTURE_TIMESTAMP".equals(flag) || "ANOMALOUS_PAST_TIMESTAMP".equals(flag)) {
                Instant fallbackInstant = (article.getCollectedAt() != null) ? article.getCollectedAt() : now;
                return new TimestampNormalizationDto(fallbackInstant, TimestampConfidence.FALLBACK, "ANOMALY_FALLBACK", flag);
            }
            return new TimestampNormalizationDto(pubInstant, TimestampConfidence.EXACT, "PROVIDER_TIMESTAMP", flag);
        }

        // 2. Attempt lenient extraction from raw_metadata json if available
        if (article.getRawMetadata() != null && !article.getRawMetadata().isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(article.getRawMetadata());
                for (String fieldName : List.of("pubDate", "published", "updated", "date", "isoDate")) {
                    if (root.hasNonNull(fieldName)) {
                        String rawDateStr = root.get(fieldName).asText();
                        Instant parsed = tryParseLenient(rawDateStr);
                        if (parsed != null) {
                            String flag = checkAnomalies(parsed, now);
                            return new TimestampNormalizationDto(parsed, TimestampConfidence.ESTIMATED, "METADATA_" + fieldName.toUpperCase(Locale.ROOT), flag);
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Failed parsing raw metadata for date: {}", e.getMessage());
            }
        }

        // 3. True missing timestamp: NEVER fabricate a publication date. Fallback to collectedAt.
        Instant fallbackInstant = (article.getCollectedAt() != null) ? article.getCollectedAt() : now;
        return new TimestampNormalizationDto(
                fallbackInstant,
                TimestampConfidence.FALLBACK,
                "COLLECTED_AT_FALLBACK",
                "MISSING_PUBLICATION_DATE"
        );
    }

    public Instant tryParseLenient(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) return null;
        String clean = dateStr.trim();

        for (DateTimeFormatter formatter : LENIENT_FORMATTERS) {
            try {
                return Instant.from(formatter.parse(clean));
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private String checkAnomalies(Instant pubInstant, Instant now) {
        // Flag dates more than 2 hours in the future
        if (pubInstant.isAfter(now.plus(Duration.ofHours(2)))) {
            return "FUTURE_TIMESTAMP";
        }
        // Flag dates prior to 1990
        if (pubInstant.isBefore(Instant.parse("1990-01-01T00:00:00Z"))) {
            return "ANOMALOUS_PAST_TIMESTAMP";
        }
        return null;
    }
}
