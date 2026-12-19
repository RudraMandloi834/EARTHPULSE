package com.earthpulse.api.cricket.model;

/**
 * Normalized extras breakdown within a cricket innings.
 * Missing fields remain {@code null}, never fabricated zeroes.
 */
public record CricketExtras(
        Integer total,
        Integer byes,
        Integer legByes,
        Integer wides,
        Integer noBalls,
        Integer penalty) {
}
