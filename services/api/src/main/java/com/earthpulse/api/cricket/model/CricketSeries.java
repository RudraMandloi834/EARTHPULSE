package com.earthpulse.api.cricket.model;

/**
 * A cricket series.
 */
public record CricketSeries(String id, String name, CricketMatchFormat format, Integer season,
                            int matchCount, CricketSeriesStatus status) {
}
