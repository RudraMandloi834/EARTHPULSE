package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.model.CricketMatchFormat;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Cautious identity evidence used to decide whether two provider records are
 * the same cricket match. Canonical team identities, scheduled time window,
 * format compatibility, category/scope and competition evidence are evaluated
 * together so men's, women's, youth and franchise teams never collide.
 */
public record MatchIdentity(List<String> teamNames,
                            CricketMatchFormat format,
                            OffsetDateTime scheduledAt,
                            String series,
                            List<String> canonicalTeamIds,
                            String category,
                            String scope,
                            String venue) {

    /** Backward-compatible constructor used by existing adapters/tests. */
    public MatchIdentity(List<String> teamNames,
                         CricketMatchFormat format,
                         OffsetDateTime scheduledAt,
                         String series) {
        this(teamNames, format, scheduledAt, series, List.of(), null, null, null);
    }

    public List<String> normalizedTeams() {
        return teamNames == null ? List.of() : teamNames.stream()
                .map(CricketIdentityUtils::normalize)
                .filter(value -> !value.isBlank())
                .sorted()
                .toList();
    }

    public List<String> normalizedCanonicalIds() {
        return canonicalTeamIds == null ? List.of() : canonicalTeamIds.stream()
                .filter(value -> value != null && !value.isBlank())
                .sorted()
                .toList();
    }

    public String key() {
        String teamSegment = !normalizedCanonicalIds().isEmpty()
                ? String.join(",", normalizedCanonicalIds())
                : String.join(",", normalizedTeams());
        String key = "teams=" + teamSegment
                + "|format=" + (format == null ? "unknown" : format.name())
                + "|date=" + (scheduledAt == null ? "unknown" : scheduledAt.toLocalDate())
                + "|series=" + CricketIdentityUtils.normalize(series);
        return key.length() > 255 ? key.substring(0, 255) : key;
    }
}
