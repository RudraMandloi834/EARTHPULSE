package com.earthpulse.api.cricket.model;

/**
 * Match-specific performance of one player.
 *
 * <p>Highlightly publishes batting and bowling cards per innings but only team
 * fielding totals, so there is no per-player fielding block: the fielding
 * component is intentionally absent rather than shown as zero.</p>
 */
public record PlayerMatchPerformance(
        String matchId,
        String team,
        String playerName,
        PlayerBattingPerformance batting,
        PlayerBowlingPerformance bowling,
        String source) {

    public boolean hasAnyComponent() {
        return batting != null || bowling != null;
    }
}
