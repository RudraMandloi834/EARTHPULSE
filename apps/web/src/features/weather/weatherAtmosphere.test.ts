import fs from "fs";
import path from "path";
import { describe, it, expect } from "vitest";
import { resolveWeatherAtmosphere } from "./weatherAtmosphere";

describe("Dynamic Weather Atmosphere Resolution & Scoping", () => {
  it("maps Open-Meteo WMO codes and conditions across sunny, rain, haze, cloudy, snow, and thunderstorm", () => {
    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 29, weatherCode: 0, condition: "Clear sky", isDay: 1 },
      })
    ).toEqual({ scene: "sunny", isNight: false, label: "Sunny" });

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 21, weatherCode: 0, condition: "Clear sky", isDay: 0 },
      })
    ).toEqual({ scene: "sunny", isNight: true, label: "Clear Night" });

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 18, weatherCode: 63, condition: "Moderate rain" },
      })
    ).toEqual({ scene: "rain", isNight: false, label: "Rain" });

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 24, weatherCode: 45, condition: "Fog / Haze" },
      })
    ).toEqual({ scene: "haze", isNight: false, label: "Haze" });

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 16, weatherCode: 3, condition: "Overcast" },
      })
    ).toEqual({ scene: "cloudy", isNight: false, label: "Cloudy" });

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: -2, weatherCode: 73, condition: "Moderate snow" },
      })
    ).toEqual({ scene: "snow", isNight: false, label: "Snow" });

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 22, weatherCode: 95, condition: "Thunderstorm" },
      })
    ).toEqual({ scene: "thunderstorm", isNight: false, label: "Thunderstorm" });
  });

  it("never fabricates sunny or rainy scenes when loading, failing, or missing weather data", () => {
    expect(
      resolveWeatherAtmosphere({ current: null, isLoading: true }).scene
    ).toBe("neutral");

    expect(
      resolveWeatherAtmosphere({
        current: { temperatureC: 28, weatherCode: 0, condition: "Sunny" },
        error: "Network timeout",
      }).scene
    ).toBe("neutral");

    expect(
      resolveWeatherAtmosphere({ current: null, isLoading: false, error: null }).scene
    ).toBe("neutral");
  });

  it("scopes WeatherAtmosphere strictly inside the Weather face and pauses animations when inactive", () => {
    const panelSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/weather/EnvironmentalDetailPanel.tsx"),
      "utf-8"
    );
    const newsDrawerSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/news/NewsDrawer.tsx"),
      "utf-8"
    );
    const atmoSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/weather/WeatherAtmosphere.tsx"),
      "utf-8"
    );

    // Mounted strictly inside front (Weather) face only, never in back (News) face or Global News drawer
    const frontIdx = panelSource.indexOf('data-testid="location-face-weather"');
    const backIdx = panelSource.indexOf('data-testid="location-news-first-party-panel"');
    const atmoIdx = panelSource.indexOf("<WeatherAtmosphere");

    expect(frontIdx).toBeGreaterThan(-1);
    expect(backIdx).toBeGreaterThan(frontIdx);
    expect(atmoIdx).toBeGreaterThan(frontIdx);
    expect(atmoIdx).toBeLessThan(backIdx);
    expect(newsDrawerSource).not.toContain("WeatherAtmosphere");

    // Verifies pause mechanism & crossfade duration
    expect(atmoSource).toContain("data-animations-paused");
    expect(atmoSource).toContain("duration-[850ms]");
  });
});
