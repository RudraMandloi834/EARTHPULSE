package com.earthpulse.api.cricket.model;

/**
 * A team standing within a league. Missing numeric fields remain {@code null},
 * never fabricated zeroes.
 */
public record TeamStanding(String teamName, Integer played, Integer won, Integer lost, Integer tied,
                           Integer points, String netRunRate) {
}
