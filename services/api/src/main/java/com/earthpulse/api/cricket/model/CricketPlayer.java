package com.earthpulse.api.cricket.model;

import java.util.List;
import java.util.Map;

/**
 * A cricket player with profile data, summary statistics and explicit
 * statistics-coverage metadata. Null values mean the provider did not supply
 * that scope; no career statistics are fabricated on the server.
 *
 * <p>{@code formats} carries the per-format, per-season career breakdown
 * published by Highlightly (Tests, ODIs, T20Is). It is empty for providers
 * that do not publish that structure.</p>
 *
 * <p>{@code matchPerformance} carries match-specific figures when the caller
 * asked for one particular match; it is {@code null} otherwise.</p>
 */
public record CricketPlayer(String id, String name, String team, Map<String, Object> profile,
                            List<PlayerSummary> summary, CricketProvider provider,
                            CricketPlayerCoverage coverage,
                            List<PlayerFormatSummary> formats,
                            PlayerMatchPerformance matchPerformance) {

    /** Backward-compatible constructor for callers without coverage metadata. */
    public CricketPlayer(String id, String name, String team, Map<String, Object> profile,
                         List<PlayerSummary> summary) {
        this(id, name, team, profile, summary, null, null, null, null);
    }

    /** Backward-compatible constructor for callers without format breakdown. */
    public CricketPlayer(String id, String name, String team, Map<String, Object> profile,
                         List<PlayerSummary> summary, CricketProvider provider,
                         CricketPlayerCoverage coverage) {
        this(id, name, team, profile, summary, provider, coverage, null, null);
    }

    public List<PlayerFormatSummary> safeFormats() {
        return formats == null ? List.of() : formats;
    }
}
