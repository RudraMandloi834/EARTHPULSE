import fs from "fs";
import path from "path";
import { describe, expect, it } from "vitest";
import type { ReverseGeocodeLocationDto } from "@/lib/api";
import {
  buildLocationRows,
  formatCoordinatePair,
  formatInrAmount,
  formatQuoteTimestamp,
  formatRateChange,
  getLocationStatusLabel,
  getLocalityKindLabel,
} from "./LocationIntelligenceSections";

const LOCATION_FIXTURE: ReverseGeocodeLocationDto = {
  status: "OK",
  latitude: 28.6139,
  longitude: 77.209,
  providerLatitude: 28.6139,
  providerLongitude: 77.209,
  locality: "New Delhi",
  localityKind: "CITY",
  district: "New Delhi",
  state: "Delhi",
  country: "India",
  countryCode: "IN",
  flag: "🇮🇳",
  timezone: null,
  ocean: null,
  displayName: "New Delhi, Delhi, India",
  provider: "Nominatim (OpenStreetMap)",
  attribution: "© OpenStreetMap contributors, ODbL 1.0",
  attributionUrl: "https://www.openstreetmap.org/copyright",
  retrievedAt: "2026-12-11T00:00:00.000Z",
  cached: false,
  stale: false,
  warnings: [],
};

describe("location intelligence panel formatting", () => {
  it("preserves five-decimal clicked coordinates with hemispheres", () => {
    expect(formatCoordinatePair(28.6139, 77.209)).toBe(
      "28.61390°N, 77.20900°E"
    );
    expect(formatCoordinatePair(-33.86882, -151.20929)).toBe(
      "33.86882°S, 151.20929°W"
    );
  });

  it("formats INR amounts without inventing a value", () => {
    expect(formatInrAmount(1)).toBe("₹1.00");
    expect(formatInrAmount(1000)).toBe("₹1,000.00");
    expect(formatInrAmount(0.0035)).toContain("0.0035");
    expect(formatInrAmount(null)).toBe("—");
  });

  it("formats previous-quote change truthfully", () => {
    expect(formatRateChange(0.42)).toBe("+0.42%");
    expect(formatRateChange(-1.5)).toBe("-1.50%");
    expect(formatRateChange(null)).toBe("Not available");
  });

  it("labels statuses and locality kinds without overstating verification", () => {
    expect(getLocationStatusLabel("OK")).toBe("Verified");
    expect(getLocationStatusLabel("COUNTRY_ONLY")).toBe("Country only");
    expect(getLocationStatusLabel("OCEAN")).toBe("Open water");
    expect(getLocationStatusLabel("UNAVAILABLE")).toBe("Unresolved");
    expect(getLocalityKindLabel("NEIGHBOURHOOD")).toBe("Neighbourhood");
    expect(getLocalityKindLabel(null)).toBe("");
  });

  it("builds a readable hierarchy and falls back to the weather timezone", () => {
    const rows = buildLocationRows(LOCATION_FIXTURE, "Asia/Kolkata");
    expect(rows).toEqual([
      { label: "City", value: "New Delhi" },
      { label: "District", value: "New Delhi" },
      { label: "State / Province", value: "Delhi" },
      { label: "Country", value: "India (IN)" },
      { label: "Time zone", value: "Asia/Kolkata" },
    ]);
  });

  it("formats quote timestamps and handles missing timestamps", () => {
    expect(formatQuoteTimestamp("2026-12-11T00:02:31.000Z")).toContain("2026");
    expect(formatQuoteTimestamp(null)).toBe("Not available");
    expect(formatQuoteTimestamp("not-a-date")).toBe("Not available");
  });
});

describe("location intelligence panel integration regression", () => {
  const componentDir = path.resolve(process.cwd(), "src/components/weather");
  const panelSource = fs.readFileSync(
    path.join(componentDir, "EnvironmentalDetailPanel.tsx"),
    "utf8"
  );
  const sectionSource = fs.readFileSync(
    path.join(componentDir, "LocationIntelligenceSections.tsx"),
    "utf8"
  );

  it("mounts both intelligence sections inside the existing panel", () => {
    expect(panelSource).toContain("LocationIntelligenceSections");
    expect(sectionSource).toContain("Location Intelligence");
    expect(sectionSource).toContain("Currency Intelligence");
    expect(sectionSource).toContain('data-testid="location-intelligence"');
  });

  it("keeps the existing Weather and News tabs intact", () => {
    expect(panelSource).toContain('data-testid="tab-weather"');
    expect(panelSource).toContain('data-testid="tab-location-news"');
    expect(panelSource).toContain('data-testid="location-flip-container"');
    expect(panelSource).toContain('data-testid="time-day-context"');
  });

  it("uses truthful status labels and never fabricates a rate", () => {
    expect(sectionSource).toContain("Rate Unavailable");
    expect(sectionSource).toContain("Previous quote");
    expect(sectionSource).toContain("Quote time");
    expect(sectionSource).toContain("No rate was");
    expect(sectionSource).toContain("inferred");
    expect(sectionSource).toContain("DELAYED");
    expect(sectionSource).toContain("STALE");
    expect(sectionSource).toContain("UNAVAILABLE");
    expect(sectionSource).not.toMatch(/Math\.random\(/);
  });
});
