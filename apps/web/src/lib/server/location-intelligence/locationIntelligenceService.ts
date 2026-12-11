/**
 * Combined location intelligence: verified reverse geocode → country currency → INR rate.
 * The lookups are composed server-side so the browser makes one same-origin request.
 */

import type { LocationIntelligenceDto } from "@/lib/api";
import { resolveCountryCurrency } from "./countryCurrency";
import { getCurrencyRate, type ExchangeRateOptions, clearExchangeRateCaches } from "./exchangeRates";
import {
  clearReverseGeocodeCache,
  reverseGeocode,
  type ReverseGeocodeOptions,
} from "./reverseGeocode";

export interface LocationIntelligenceOptions
  extends ReverseGeocodeOptions,
    ExchangeRateOptions {}

export function clearLocationIntelligenceCaches(): void {
  clearReverseGeocodeCache();
  clearExchangeRateCaches();
}

export async function getLocationIntelligence(
  lat: number,
  lon: number,
  options: LocationIntelligenceOptions = {}
): Promise<LocationIntelligenceDto> {
  const nowMs = options.nowMs ?? Date.now();
  const location = await reverseGeocode(lat, lon, options);
  const warnings = [...location.warnings];
  const countryCurrency =
    (location.status === "OK" || location.status === "COUNTRY_ONLY") &&
    location.countryCode
      ? resolveCountryCurrency(location.countryCode)
      : null;

  let rate = null;
  if (countryCurrency?.primaryCurrency) {
    rate = await getCurrencyRate(
      countryCurrency.primaryCurrency.code,
      countryCurrency.countryCode,
      options
    );
    warnings.push(...rate.warnings);
  } else if (location.status !== "OCEAN") {
    warnings.push(
      "Currency intelligence is unavailable because no verified country was resolved for this point."
    );
  }

  return {
    latitude: location.latitude,
    longitude: location.longitude,
    location,
    countryCurrency,
    rate,
    retrievedAt: new Date(nowMs).toISOString(),
    warnings,
  };
}
