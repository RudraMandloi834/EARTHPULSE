package com.earthpulse.api.weather.dto;

import java.time.Instant;
import java.util.List;

/**
 * Standardized Weather Forecast and Current Conditions DTO.
 * Explicitly categorized as NUMERICAL_WEATHER_PREDICTION / MODEL_ESTIMATE.
 */
public record WeatherResponse(
        double latitude,
        double longitude,
        Double elevationMeters,
        String timezone,
        String timezoneAbbreviation,
        CurrentWeather current,
        List<HourlyForecastPoint> hourlyForecast,
        List<DailyForecastPoint> dailyForecast,
        String dataSource,
        String attribution,
        String attributionUrl,
        String dataType,
        String dataClassification,
        Instant retrievedAt
) {
    public record CurrentWeather(
            String time,
            Double temperatureC,
            Double apparentTemperatureC,
            Integer relativeHumidityPercent,
            Double precipitationMm,
            Integer cloudCoverPercent,
            Integer weatherCode,
            String condition,
            Double windSpeedKmh,
            Integer windDirectionDeg,
            Integer isDay
    ) {}

    public record HourlyForecastPoint(
            String time,
            Double temperatureC,
            Integer precipitationProbability,
            Integer weatherCode,
            String condition
    ) {}

    public record DailyForecastPoint(
            String date,
            Double maxTempC,
            Double minTempC,
            Integer precipitationProbabilityMax,
            Double precipitationSumMm,
            Integer weatherCode,
            String condition,
            String sunrise,
            String sunset
    ) {}
}
