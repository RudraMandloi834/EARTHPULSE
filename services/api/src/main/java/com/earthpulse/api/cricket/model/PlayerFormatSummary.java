package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * Career statistics for one cricket format.
 *
 * <p>Highlightly returns the career record per format and per year and never
 * publishes a single combined career total, so Earthpulse keeps the same
 * granularity: one entry per discipline, one entry per season.</p>
 *
 * @param format   provider format label (for example {@code Tests}, {@code ODIs}, {@code T20Is})
 * @param batting  per-year batting entries (empty when the provider has none)
 * @param bowling  per-year bowling entries (empty when the provider has none)
 * @param fielding per-year fielding entries (empty when the provider has none)
 */
public record PlayerFormatSummary(
        String format,
        List<PlayerSummary> batting,
        List<PlayerSummary> bowling,
        List<PlayerSummary> fielding) {

    public List<PlayerSummary> safeBatting() {
        return batting == null ? List.of() : batting;
    }

    public List<PlayerSummary> safeBowling() {
        return bowling == null ? List.of() : bowling;
    }

    public List<PlayerSummary> safeFielding() {
        return fielding == null ? List.of() : fielding;
    }

    public boolean hasAnyDiscipline() {
        return !safeBatting().isEmpty() || !safeBowling().isEmpty() || !safeFielding().isEmpty();
    }
}
