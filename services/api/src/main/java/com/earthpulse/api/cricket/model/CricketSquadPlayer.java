package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * One player inside a squad panel.
 *
 * <p>Neither Big Balls nor Highlightly publishes player photographs, so
 * {@code imageUrl} stays {@code null} and the UI renders a neutral monogram
 * instead of an invented portrait.</p>
 *
 * @param playerId         canonical Earthpulse player id (nullable when the
 *                         player could not be resolved safely)
 * @param providerPlayerId provider player id (Highlightly id when known)
 * @param captain          captain marker when the provider supplies it
 * @param wicketkeeper     wicketkeeper marker when the provider supplies it
 * @param confirmedXi      true only when the provider marks a playing XI
 */
public record CricketSquadPlayer(
        String name,
        String playerId,
        String providerPlayerId,
        List<String> roles,
        List<String> battingStyles,
        List<String> bowlingStyles,
        Boolean captain,
        Boolean wicketkeeper,
        String imageUrl,
        boolean confirmedXi) {
}
