package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Big Balls scorecard {@code meta}. The provider does not currently publish a
 * reliable scorecard timestamp (see docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md),
 * so {@code updatedAt} stays {@code null} unless a future payload supplies one
 * of the aliased keys. It is never inferred.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsScorecardMetaDto(
        Boolean available,
        String source,
        Boolean cached,
        @JsonProperty("updated_at")
        @JsonAlias({"updatedAt", "fetched_at", "fetchedAt", "generated_at", "generatedAt", "timestamp"})
        String updatedAt) {

    /** Backward-compatible constructor for callers without a provider timestamp. */
    public BigBallsScorecardMetaDto(Boolean available, String source, Boolean cached) {
        this(available, source, cached, null);
    }
}
