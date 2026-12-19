package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * Summary statistics for a cricket player for a given year.
 */
public record PlayerSummary(Integer year, List<PlayerStat> statistics) {
}
