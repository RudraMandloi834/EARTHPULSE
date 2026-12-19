package com.earthpulse.api.cricket.model;

/**
 * Batting partnership entry supplied by a provider scorecard.
 */
public record CricketPartnership(
        Integer wicketNumber,
        String batterOne,
        String batterTwo,
        Integer runs,
        Integer balls) {
}
