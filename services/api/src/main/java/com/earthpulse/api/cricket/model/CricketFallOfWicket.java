package com.earthpulse.api.cricket.model;

/**
 * Fall-of-wicket entry supplied by a provider scorecard.
 */
public record CricketFallOfWicket(
        Integer wicketNumber,
        String player,
        Integer score,
        String overs) {
}
