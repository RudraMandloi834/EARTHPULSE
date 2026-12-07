package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.WeatherResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Client for fetching weather forecasts and current atmospheric conditions from Open-Meteo.
 * API: https://open-meteo.com/en/docs
 */
@Component
public class OpenMeteoWeatherClient {

    private static final Logger log = LoggerFactory.getLogger(OpenMeteoWeatherClient.class);

    private final WeatherProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public OpenMeteoWeatherClient(WeatherProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "EARTHPULSE/1.0 (Earth Intelligence Platform)")
                .build();
    }

    public OpenMeteoWeatherClient(WeatherProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Fetches current conditions, 24h hourly forecast, and 7-day daily forecast for coordinates.
     */
    public WeatherResponse fetchWeather(double latitude, double longitude) {
        validateCoordinates(latitude, longitude);

        String uri = UriComponentsBuilder.fromHttpUrl(properties.getOpenMeteoWeatherUrl())
                .queryParam("latitude", latitude)
                .queryParam("longitude", longitude)
                .queryParam("current", "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,wind_speed_10m,wind_direction_10m")
                .queryParam("hourly", "temperature_2m,precipitation_probability,weather_code")
                .queryParam("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,sunrise,sunset")
                .queryParam("forecast_days", 7)
                .queryParam("timezone", "auto")
                .toUriString();

        log.debug("Calling Open-Meteo Weather API: {}", uri);

        try {
            String rawJson = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("Open-Meteo weather response was empty");
            }

            return parseWeather(rawJson, latitude, longitude);
        } catch (Exception e) {
            log.error("Failed to retrieve weather from Open-Meteo for ({}, {}): {}", latitude, longitude, e.getMessage());
            throw new RuntimeException("Open-Meteo weather service error: " + e.getMessage(), e);
        }
    }

    public WeatherResponse parseWeather(String rawJson, double requestedLat, double requestedLon) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);

            double lat = root.path("latitude").asDouble(requestedLat);
            double lon = root.path("longitude").asDouble(requestedLon);
            Double elevation = root.has("elevation") ? root.path("elevation").asDouble() : null;
            String timezone = root.path("timezone").asText("UTC");
            String timezoneAbbr = root.path("timezone_abbreviation").asText("UTC");

            JsonNode current = root.path("current");
            WeatherResponse.CurrentWeather currentWeather = null;
            if (!current.isMissingNode()) {
                int code = current.path("weather_code").asInt(0);
                Integer isDay = current.has("is_day") ? current.path("is_day").asInt() : null;
                currentWeather = new WeatherResponse.CurrentWeather(
                        current.path("time").asText(),
                        current.has("temperature_2m") ? current.path("temperature_2m").asDouble() : null,
                        current.has("apparent_temperature") ? current.path("apparent_temperature").asDouble() : null,
                        current.has("relative_humidity_2m") ? current.path("relative_humidity_2m").asInt() : null,
                        current.has("precipitation") ? current.path("precipitation").asDouble() : null,
                        current.has("cloud_cover") ? current.path("cloud_cover").asInt() : null,
                        code,
                        getWmoConditionDescription(code),
                        current.has("wind_speed_10m") ? current.path("wind_speed_10m").asDouble() : null,
                        current.has("wind_direction_10m") ? current.path("wind_direction_10m").asInt() : null,
                        isDay
                );
            }

            List<WeatherResponse.HourlyForecastPoint> hourly = new ArrayList<>();
            JsonNode hourlyNode = root.path("hourly");
            if (!hourlyNode.isMissingNode()) {
                JsonNode times = hourlyNode.path("time");
                JsonNode temps = hourlyNode.path("temperature_2m");
                JsonNode precipProbs = hourlyNode.path("precipitation_probability");
                JsonNode codes = hourlyNode.path("weather_code");

                int count = Math.min(times.size(), 24);
                for (int i = 0; i < count; i++) {
                    int c = codes.has(i) ? codes.get(i).asInt(0) : 0;
                    hourly.add(new WeatherResponse.HourlyForecastPoint(
                            times.get(i).asText(),
                            temps.has(i) ? temps.get(i).asDouble() : null,
                            precipProbs.has(i) ? precipProbs.get(i).asInt() : null,
                            c,
                            getWmoConditionDescription(c)
                    ));
                }
            }

            List<WeatherResponse.DailyForecastPoint> daily = new ArrayList<>();
            JsonNode dailyNode = root.path("daily");
            if (!dailyNode.isMissingNode()) {
                JsonNode dates = dailyNode.path("time");
                JsonNode maxTemps = dailyNode.path("temperature_2m_max");
                JsonNode minTemps = dailyNode.path("temperature_2m_min");
                JsonNode precipProbs = dailyNode.path("precipitation_probability_max");
                JsonNode precipSums = dailyNode.path("precipitation_sum");
                JsonNode codes = dailyNode.path("weather_code");

                int count = dates.size();
                for (int i = 0; i < count; i++) {
                    int c = codes.has(i) ? codes.get(i).asInt(0) : 0;
                    String sunrise = null;
                    if (dailyNode.has("sunrise") && dailyNode.path("sunrise").size() > i && dailyNode.path("sunrise").get(i).isTextual()) {
                        sunrise = dailyNode.path("sunrise").get(i).asText(null);
                    }
                    String sunset = null;
                    if (dailyNode.has("sunset") && dailyNode.path("sunset").size() > i && dailyNode.path("sunset").get(i).isTextual()) {
                        sunset = dailyNode.path("sunset").get(i).asText(null);
                    }
                    daily.add(new WeatherResponse.DailyForecastPoint(
                            dates.get(i).asText(),
                            maxTemps.has(i) ? maxTemps.get(i).asDouble() : null,
                            minTemps.has(i) ? minTemps.get(i).asDouble() : null,
                            precipProbs.has(i) ? precipProbs.get(i).asInt() : null,
                            precipSums.has(i) ? precipSums.get(i).asDouble() : null,
                            c,
                            getWmoConditionDescription(c),
                            sunrise,
                            sunset
                    ));
                }
            }

            return new WeatherResponse(
                    lat,
                    lon,
                    elevation,
                    timezone,
                    timezoneAbbr,
                    currentWeather,
                    hourly,
                    daily,
                    "Open-Meteo Global Weather Forecast",
                    "Weather data by Open-Meteo.com",
                    "https://open-meteo.com/",
                    "NUMERICAL_WEATHER_PREDICTION",
                    "MODEL_ESTIMATE",
                    Instant.now()
            );
        } catch (Exception e) {
            log.error("Failed to parse Open-Meteo weather JSON: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid Open-Meteo weather response payload", e);
        }
    }

    public static String getWmoConditionDescription(int code) {
        return switch (code) {
            case 0 -> "Clear sky";
            case 1 -> "Mainly clear";
            case 2 -> "Partly cloudy";
            case 3 -> "Overcast";
            case 45 -> "Fog";
            case 48 -> "Depositing rime fog";
            case 51 -> "Light drizzle";
            case 53 -> "Moderate drizzle";
            case 55 -> "Dense drizzle";
            case 56, 57 -> "Freezing drizzle";
            case 61 -> "Slight rain";
            case 63 -> "Moderate rain";
            case 65 -> "Heavy rain";
            case 66, 67 -> "Freezing rain";
            case 71 -> "Slight snow fall";
            case 73 -> "Moderate snow fall";
            case 75 -> "Heavy snow fall";
            case 77 -> "Snow grains";
            case 80 -> "Slight rain showers";
            case 81 -> "Moderate rain showers";
            case 82 -> "Violent rain showers";
            case 85, 86 -> "Snow showers";
            case 95 -> "Thunderstorm";
            case 96, 99 -> "Thunderstorm with hail";
            default -> "Atmospheric conditions code " + code;
        };
    }

    private void validateCoordinates(double latitude, double longitude) {
        if (latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Latitude must be between -90 and 90 degrees. Received: " + latitude);
        }
        if (longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Longitude must be between -180 and 180 degrees. Received: " + longitude);
        }
    }
}
