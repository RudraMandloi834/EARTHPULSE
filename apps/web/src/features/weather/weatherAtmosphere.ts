import type { WeatherDto } from "@/lib/api";

export type WeatherAtmosphereInputCurrent = Partial<NonNullable<WeatherDto["current"]>>;

export type WeatherSceneKind =
  | "neutral"
  | "sunny"
  | "cloudy"
  | "haze"
  | "rain"
  | "snow"
  | "thunderstorm";

export interface WeatherAtmosphereResolution {
  scene: WeatherSceneKind;
  isNight: boolean;
  label: string;
}

/**
 * Resolves the atmospheric visual scene deterministically from real Open-Meteo
 * weather telemetry without ever fabricating conditions when loading or failing.
 */
export function resolveWeatherAtmosphere(params: {
  current?: WeatherAtmosphereInputCurrent | null;
  isLoading?: boolean;
  error?: string | null;
}): WeatherAtmosphereResolution {
  const { current, isLoading = false, error = null } = params;

  if (error || !current) {
    return {
      scene: "neutral",
      isNight: false,
      label: isLoading ? "Loading atmosphere" : "Neutral atmosphere",
    };
  }

  const isNight = current.isDay === 0;
  const code = current.weatherCode;
  const conditionLower = (current.condition || "").toLowerCase();

  if (
    code === 95 ||
    code === 96 ||
    code === 99 ||
    conditionLower.includes("thunder") ||
    conditionLower.includes("lightning") ||
    conditionLower.includes("squall")
  ) {
    return { scene: "thunderstorm", isNight, label: "Thunderstorm" };
  }

  if (
    code === 71 ||
    code === 73 ||
    code === 75 ||
    code === 77 ||
    code === 85 ||
    code === 86 ||
    conditionLower.includes("snow") ||
    conditionLower.includes("sleet") ||
    conditionLower.includes("blizzard") ||
    conditionLower.includes("flurr")
  ) {
    return { scene: "snow", isNight, label: "Snow" };
  }

  if (
    (code != null &&
      ((code >= 51 && code <= 67) || (code >= 80 && code <= 82))) ||
    conditionLower.includes("rain") ||
    conditionLower.includes("drizzle") ||
    conditionLower.includes("shower")
  ) {
    return { scene: "rain", isNight, label: "Rain" };
  }

  if (
    code === 45 ||
    code === 48 ||
    conditionLower.includes("haze") ||
    conditionLower.includes("fog") ||
    conditionLower.includes("mist") ||
    conditionLower.includes("smoke") ||
    conditionLower.includes("dust") ||
    conditionLower.includes("smog")
  ) {
    return { scene: "haze", isNight, label: "Haze" };
  }

  if (
    code === 0 ||
    code === 1 ||
    conditionLower.includes("clear") ||
    conditionLower.includes("sunny")
  ) {
    return { scene: "sunny", isNight, label: isNight ? "Clear Night" : "Sunny" };
  }

  if (
    code === 2 ||
    code === 3 ||
    conditionLower.includes("cloud") ||
    conditionLower.includes("overcast")
  ) {
    return { scene: "cloudy", isNight, label: "Cloudy" };
  }

  return { scene: "cloudy", isNight, label: "Atmospheric" };
}
