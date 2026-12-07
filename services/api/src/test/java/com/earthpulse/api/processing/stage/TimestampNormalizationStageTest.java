package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.processing.dto.TimestampNormalizationDto;
import com.earthpulse.api.processing.model.TimestampConfidence;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TimestampNormalizationStageTest {

    private TimestampNormalizationStage stage;

    @BeforeEach
    void setUp() {
        stage = new TimestampNormalizationStage(new ObjectMapper());
    }

    @Test
    @DisplayName("Should normalize explicit published date to UTC with EXACT confidence")
    void testNormalizeExplicitDate() {
        CollectedArticleEntity article = new CollectedArticleEntity();
        article.setId(UUID.randomUUID());
        Instant pubDate = Instant.parse("2026-11-10T14:30:00Z");
        article.setPublishedAt(pubDate);
        article.setCollectedAt(Instant.now());

        TimestampNormalizationDto result = stage.normalize(article);

        assertThat(result.normalizedInstant()).isEqualTo(pubDate);
        assertThat(result.confidence()).isEqualTo(TimestampConfidence.EXACT);
        assertThat(result.missingFlag()).isNull();
    }

    @Test
    @DisplayName("Should parse RFC 1123 / RSS standard dates safely from raw metadata")
    void testParseRfc1123DateFromMetadata() {
        CollectedArticleEntity article = new CollectedArticleEntity();
        article.setId(UUID.randomUUID());
        article.setPublishedAt(null);
        article.setRawMetadata("{\"pubDate\": \"Tue, 10 Nov 2026 14:30:00 GMT\"}");
        article.setCollectedAt(Instant.now());

        TimestampNormalizationDto result = stage.normalize(article);

        assertThat(result.normalizedInstant()).isNotNull();
        assertThat(result.confidence()).isEqualTo(TimestampConfidence.ESTIMATED);
        assertThat(result.missingFlag()).isNull();
    }

    @Test
    @DisplayName("Should detect future timestamps and flag them as FUTURE_TIMESTAMP")
    void testDetectFutureTimestamp() {
        CollectedArticleEntity article = new CollectedArticleEntity();
        article.setId(UUID.randomUUID());
        Instant collectedAt = Instant.now();
        Instant futureDate = collectedAt.plus(5, ChronoUnit.DAYS);

        article.setPublishedAt(futureDate);
        article.setCollectedAt(collectedAt);

        TimestampNormalizationDto result = stage.normalize(article);

        assertThat(result.missingFlag()).isEqualTo("FUTURE_TIMESTAMP");
        assertThat(result.confidence()).isEqualTo(TimestampConfidence.FALLBACK);
        assertThat(result.normalizedInstant()).isEqualTo(collectedAt);
    }

    @Test
    @DisplayName("Should detect anomalous past timestamps older than 30 years")
    void testDetectAnomalousPastTimestamp() {
        CollectedArticleEntity article = new CollectedArticleEntity();
        article.setId(UUID.randomUUID());
        article.setPublishedAt(Instant.parse("1980-01-01T00:00:00Z"));
        article.setCollectedAt(Instant.now());

        TimestampNormalizationDto result = stage.normalize(article);

        assertThat(result.missingFlag()).isEqualTo("ANOMALOUS_PAST_TIMESTAMP");
        assertThat(result.confidence()).isEqualTo(TimestampConfidence.FALLBACK);
    }

    @Test
    @DisplayName("Should fallback safely to collectedAt when published date is missing without fabricating dates")
    void testMissingPublishedDate() {
        CollectedArticleEntity article = new CollectedArticleEntity();
        article.setId(UUID.randomUUID());
        article.setPublishedAt(null);
        Instant collectedAt = Instant.parse("2026-11-11T10:00:00Z");
        article.setCollectedAt(collectedAt);

        TimestampNormalizationDto result = stage.normalize(article);

        assertThat(result.normalizedInstant()).isEqualTo(collectedAt);
        assertThat(result.confidence()).isEqualTo(TimestampConfidence.FALLBACK);
        assertThat(result.missingFlag()).isEqualTo("MISSING_PUBLICATION_DATE");
    }
}
