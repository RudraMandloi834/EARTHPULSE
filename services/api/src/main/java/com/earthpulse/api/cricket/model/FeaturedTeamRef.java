package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Featured-match team information resolved from canonical PostgreSQL team
 * identity and the persisted match teams payload.
 *
 * <p>{@code logoUrl} is deliberately always {@code null} in this phase: the
 * only logo URLs persisted in the database are provider-hosted images whose
 * licences have not been verified, and the platform must not expose unlicensed
 * imagery. The frontend falls back to the existing derived monogram treatment.
 * The field exists so a future licensed crest source can be wired without an
 * API shape change.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FeaturedTeamRef(
        String id,
        String name,
        String shortName,
        String color,
        String logoUrl) {
}
