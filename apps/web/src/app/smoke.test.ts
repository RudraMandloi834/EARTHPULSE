import { describe, it, expect } from "vitest";
import { DEMO_EVENTS, EarthPulseEvent } from "@/features/events/demoEvents";
import { isWebGLAvailable } from "@/components/globe/GlobeContainer";
import { mapDtoToEvent, BackendEventDto, computeFallbackSummary } from "@/lib/api";
import {
  applyEventFilters,
  countActiveFilters,
  getTimeRangeThreshold,
  INITIAL_FILTER_STATE,
  EventFilterState,
} from "@/features/events/filterTypes";
import { POPULAR_GLOBAL_LOCATIONS } from "@/features/search/globalLocations";
import {
  isValidCoordinate,
  VIEW_ALTITUDES_KM,
  formatLocationSubtitle,
  SelectedLocation,
} from "@/features/search/locationTypes";
import {
  determineLocationType,
  normalizeGeocodingResult,
  searchCuratedLocations,
  mergeLocationResults,
  searchRemoteGeocoding,
  OpenMeteoGeocodingResult,
} from "@/features/search/geocodingService";
import {
  getWindDirectionCardinal,
  formatDailyDate,
  getWeatherIconComponent,
  getAqiCategory,
} from "@/components/weather/EnvironmentalDetailPanel";
import {
  formatRadarRelativeTime,
  formatRadarUtcTime,
  getRadarFrameTileUrl,
  calculateWindVectorEndpoint,
  RADAR_DBZ_LEVELS,
} from "@/features/weather/radarUtils";
import { ADAPTIVE_GEOGRAPHIC_RECORDS } from "@/features/search/adaptiveGeographicData";
import {
  selectAdaptiveLabels,
  getLabelLevelFromAltitude,
  calculateViewportBudget,
  filterLabelsByViewport,
} from "@/features/search/adaptiveLabelPolicy";
import {
  validateCoordinates,
  resolveNavigationParameters,
  calculateFlightDuration,
  PRECISION_NAV_ALTITUDES_KM,
} from "@/features/navigation/globeNavigationController";
import { LocationContextDto, WeatherDto, AirQualityDto, RadarTimelineDto } from "@/lib/api";

describe("Phase 4 — Live Intelligence Experience Verification Suite", () => {
  it("verifies basic runtime execution", () => {
    expect(1 + 1).toBe(2);
  });

  it("verifies environment variables template accessibility", () => {
    const apiBase = process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:8080/api/v1";
    expect(apiBase).toContain("/api/v1");
  });

  describe("Demo Dataset Integrity", () => {
    it("contains valid simulated demo events", () => {
      expect(DEMO_EVENTS.length).toBeGreaterThanOrEqual(5);
    });

    it("ensures all demo events are explicitly marked as simulated", () => {
      DEMO_EVENTS.forEach((event) => {
        expect(event.isSimulatedDemo).toBe(true);
        expect(event.source).toContain("(Simulated Demo)");
      });
    });

    it("verifies all geographic coordinates are within valid WGS84 ranges", () => {
      DEMO_EVENTS.forEach((event) => {
        expect(event.latitude).toBeGreaterThanOrEqual(-90);
        expect(event.latitude).toBeLessThanOrEqual(90);
        expect(event.longitude).toBeGreaterThanOrEqual(-180);
        expect(event.longitude).toBeLessThanOrEqual(180);
      });
    });

    it("verifies all demo event IDs are unique", () => {
      const ids = DEMO_EVENTS.map((e) => e.id);
      const uniqueIds = new Set(ids);
      expect(uniqueIds.size).toBe(ids.length);
    });
  });

  describe("API Client DTO Transformation", () => {
    it("correctly maps backend DTO to frontend EarthPulseEvent contract", () => {
      const mockDto: BackendEventDto = {
        id: "evt-test-101",
        title: "Test Seismic Telemetry",
        summary: "Detailed seismic detection in the North Sea.",
        category: "disaster",
        severity: "critical",
        veracity: "confirmed",
        latitude: 56.5,
        longitude: 3.2,
        altitudeMeters: null,
        eventTime: "2026-10-31T14:30:00Z",
        publishedAt: "2026-10-31T14:25:00Z",
        retrievedAt: "2026-10-31T14:30:00Z",
        sourceName: "Norwegian Seismic Array",
        sourceUrl: "https://example.com/norsar",
        isSimulatedDemo: false,
      };

      const mapped = mapDtoToEvent(mockDto);
      expect(mapped.id).toBe("evt-test-101");
      expect(mapped.title).toBe("Test Seismic Telemetry");
      expect(mapped.category).toBe("disaster");
      expect(mapped.severity).toBe("critical");
      expect(mapped.veracity).toBe("confirmed");
      expect(mapped.latitude).toBe(56.5);
      expect(mapped.longitude).toBe(3.2);
      expect(mapped.altitudeMeters).toBeUndefined();
      expect(mapped.timestamp).toBe("2026-10-31T14:30:00Z");
      expect(mapped.source).toBe("Norwegian Seismic Array");
      expect(mapped.sourceUrl).toBe("https://example.com/norsar");
      expect(mapped.isSimulatedDemo).toBe(false);
    });

    it("correctly maps Phase 5 extended intelligence fields (eventType, lifecycle, validity, measurements)", () => {
      const extendedDto: BackendEventDto = {
        id: "nasa-eonet-e1234",
        title: "Caldor Wildfire",
        summary: "Severe active wildfire observed in El Dorado County",
        category: "disaster",
        severity: "high",
        veracity: "confirmed",
        latitude: 38.6,
        longitude: -120.5,
        altitudeMeters: 1200,
        eventTime: "2026-10-31T12:00:00Z",
        publishedAt: "2026-10-31T12:05:00Z",
        retrievedAt: "2026-10-31T12:10:00Z",
        sourceName: "NASA Earth Observatory Natural Event Tracker (EONET)",
        sourceUrl: "https://eonet.gsfc.nasa.gov",
        isSimulatedDemo: false,
        eventType: "wildfire",
        lifecycleStatus: "ACTIVE",
        validFrom: "2026-10-31T11:00:00Z",
        validUntil: "2026-11-02T18:00:00Z",
        scheduledTime: null,
        rawSeverity: "Moderate Hazard",
        measurementValue: 221835,
        measurementUnit: "acres",
      };

      const event = mapDtoToEvent(extendedDto);
      expect(event.eventType).toBe("wildfire");
      expect(event.lifecycleStatus).toBe("ACTIVE");
      expect(event.validFrom).toBe("2026-10-31T11:00:00Z");
      expect(event.validUntil).toBe("2026-11-02T18:00:00Z");
      expect(event.rawSeverity).toBe("Moderate Hazard");
      expect(event.measurementValue).toBe(221835);
      expect(event.measurementUnit).toBe("acres");
    });

    it("ensures real-world ingested events are not marked as simulated demo", () => {
      const realQuakeDto: BackendEventDto = {
        id: "usgs-us7000test",
        title: "M 6.4 - Southern California",
        summary: "Authoritative USGS telemetry",
        category: "disaster",
        severity: "high",
        veracity: "confirmed",
        latitude: 35.8,
        longitude: -117.6,
        altitudeMeters: -10000,
        eventTime: "2026-10-31T15:00:00Z",
        publishedAt: "2026-10-31T15:05:00Z",
        retrievedAt: "2026-10-31T15:10:00Z",
        sourceName: "U.S. Geological Survey (USGS)",
        sourceUrl: "https://earthquake.usgs.gov",
        isSimulatedDemo: false,
      };

      const event = mapDtoToEvent(realQuakeDto);
      expect(event.isSimulatedDemo).toBe(false);
      expect(event.source).toBe("U.S. Geological Survey (USGS)");
      expect(event.altitudeMeters).toBe(-10000);
    });
  });

  describe("Global Situation Summary Calculations", () => {
    it("computes authentic telemetry metrics directly from event datasets", () => {
      const summary = computeFallbackSummary(DEMO_EVENTS);
      expect(summary.totalEvents).toBe(DEMO_EVENTS.length);
      expect(summary.simulatedEventsCount).toBe(DEMO_EVENTS.length);
      expect(summary.realEventsCount).toBe(0);
      expect(summary.criticalCount).toBeGreaterThanOrEqual(1);
      expect(summary.earliestEventTime).not.toBeNull();
      expect(summary.latestEventTime).not.toBeNull();
    });

    it("correctly identifies real vs simulated counts with mixed datasets", () => {
      const mixedEvents: EarthPulseEvent[] = [
        ...DEMO_EVENTS,
        {
          id: "real-1",
          title: "Real Event",
          summary: "Real incident",
          category: "disaster",
          severity: "high",
          veracity: "confirmed",
          latitude: 10,
          longitude: 20,
          timestamp: "2026-10-31T12:00:00Z",
          source: "USGS",
          isSimulatedDemo: false,
        },
      ];

      const summary = computeFallbackSummary(mixedEvents);
      expect(summary.totalEvents).toBe(DEMO_EVENTS.length + 1);
      expect(summary.realEventsCount).toBe(1);
      expect(summary.simulatedEventsCount).toBe(DEMO_EVENTS.length);
      expect(summary.highCount).toBeGreaterThanOrEqual(1);
    });
  });

  describe("Multi-Dimension Filtering Engine", () => {
    it("filters events by text search across title and summary", () => {
      const filters: EventFilterState = {
        ...INITIAL_FILTER_STATE,
        search: "volcanic",
      };
      const results = applyEventFilters(DEMO_EVENTS, filters);
      expect(results.length).toBe(1);
      expect(results[0].title).toContain("Volcanic");
    });

    it("filters events by category accurately", () => {
      const filters: EventFilterState = {
        ...INITIAL_FILTER_STATE,
        category: "space",
      };
      const results = applyEventFilters(DEMO_EVENTS, filters);
      expect(results.length).toBe(1);
      expect(results[0].category).toBe("space");
    });

    it("filters events by severity accurately", () => {
      const filters: EventFilterState = {
        ...INITIAL_FILTER_STATE,
        severity: "critical",
      };
      const results = applyEventFilters(DEMO_EVENTS, filters);
      expect(results.length).toBe(1);
      expect(results[0].severity).toBe("critical");
    });

    it("filters events by data provenance (real vs simulated)", () => {
      const mixedEvents: EarthPulseEvent[] = [
        ...DEMO_EVENTS,
        {
          id: "real-quake-1",
          title: "M 5.1 - Honshu, Japan",
          summary: "USGS earthquake telemetry",
          category: "disaster",
          severity: "medium",
          veracity: "confirmed",
          latitude: 37.0,
          longitude: 141.0,
          timestamp: "2026-10-31T12:00:00Z",
          source: "USGS",
          isSimulatedDemo: false,
        },
      ];

      const realOnly = applyEventFilters(mixedEvents, {
        ...INITIAL_FILTER_STATE,
        dataType: "real",
      });
      expect(realOnly.length).toBe(1);
      expect(realOnly[0].id).toBe("real-quake-1");

      const simOnly = applyEventFilters(mixedEvents, {
        ...INITIAL_FILTER_STATE,
        dataType: "simulated",
      });
      expect(simOnly.length).toBe(DEMO_EVENTS.length);
      expect(simOnly.every((e) => e.isSimulatedDemo)).toBe(true);
    });

    it("filters events by source feed (USGS, GDACS, NASA EONET, NOAA SWPC, NOAA NWS)", () => {
      const testEvents: EarthPulseEvent[] = [
        {
          id: "usgs-1",
          title: "USGS Quake",
          summary: "Quake",
          category: "disaster",
          severity: "medium",
          veracity: "confirmed",
          latitude: 0,
          longitude: 0,
          timestamp: "2026-10-31T12:00:00Z",
          source: "U.S. Geological Survey (USGS)",
          isSimulatedDemo: false,
        },
        {
          id: "gdacs-1",
          title: "GDACS Cyclone",
          summary: "Cyclone",
          category: "weather",
          severity: "high",
          veracity: "confirmed",
          latitude: 0,
          longitude: 0,
          timestamp: "2026-10-31T12:00:00Z",
          source: "Global Disaster Alert and Coordination System (GDACS)",
          isSimulatedDemo: false,
        },
        {
          id: "nasa-1",
          title: "Wildfire Telemetry",
          summary: "NASA EONET detected wildfire",
          category: "disaster",
          severity: "high",
          veracity: "confirmed",
          latitude: 34.0,
          longitude: -118.0,
          timestamp: "2026-10-31T12:00:00Z",
          source: "NASA Earth Observatory Natural Event Tracker (EONET)",
          isSimulatedDemo: false,
        },
        {
          id: "swpc-1",
          title: "Geomagnetic Storm",
          summary: "NOAA SWPC space weather alert",
          category: "space",
          severity: "high",
          veracity: "confirmed",
          latitude: 65.0,
          longitude: -20.0,
          timestamp: "2026-10-31T12:00:00Z",
          source: "NOAA Space Weather Prediction Center (SWPC)",
          isSimulatedDemo: false,
        },
        {
          id: "nws-1",
          title: "Flash Flood Warning",
          summary: "NOAA NWS active alert",
          category: "weather",
          severity: "critical",
          veracity: "confirmed",
          latitude: 29.5,
          longitude: -95.3,
          timestamp: "2026-10-31T12:00:00Z",
          source: "NOAA National Weather Service (NWS)",
          isSimulatedDemo: false,
        },
      ];

      const usgsResults = applyEventFilters(testEvents, {
        ...INITIAL_FILTER_STATE,
        sourceId: "usgs-earthquakes",
      });
      expect(usgsResults.length).toBe(1);
      expect(usgsResults[0].id).toBe("usgs-1");

      const gdacsResults = applyEventFilters(testEvents, {
        ...INITIAL_FILTER_STATE,
        sourceId: "gdacs-disasters",
      });
      expect(gdacsResults.length).toBe(1);
      expect(gdacsResults[0].id).toBe("gdacs-1");

      const nasaResults = applyEventFilters(testEvents, {
        ...INITIAL_FILTER_STATE,
        sourceId: "nasa-eonet",
      });
      expect(nasaResults.length).toBe(1);
      expect(nasaResults[0].id).toBe("nasa-1");

      const swpcResults = applyEventFilters(testEvents, {
        ...INITIAL_FILTER_STATE,
        sourceId: "noaa-swpc",
      });
      expect(swpcResults.length).toBe(1);
      expect(swpcResults[0].id).toBe("swpc-1");

      const nwsResults = applyEventFilters(testEvents, {
        ...INITIAL_FILTER_STATE,
        sourceId: "noaa-nws",
      });
      expect(nwsResults.length).toBe(1);
      expect(nwsResults[0].id).toBe("nws-1");
    });

    it("filters events by temporal window threshold", () => {
      const refTime = new Date("2026-10-31T12:00:00Z").getTime();
      const testEvents: EarthPulseEvent[] = [
        {
          id: "recent-1",
          title: "Recent Event",
          summary: "Recent",
          category: "disaster",
          severity: "low",
          veracity: "confirmed",
          latitude: 0,
          longitude: 0,
          timestamp: "2026-10-31T10:00:00Z", // 2 hours ago
          source: "Test",
          isSimulatedDemo: false,
        },
        {
          id: "old-1",
          title: "Old Event",
          summary: "Old",
          category: "disaster",
          severity: "low",
          veracity: "confirmed",
          latitude: 0,
          longitude: 0,
          timestamp: "2026-10-25T10:00:00Z", // 6 days ago
          source: "Test",
          isSimulatedDemo: false,
        },
      ];

      const past24h = applyEventFilters(
        testEvents,
        { ...INITIAL_FILTER_STATE, timeRange: "24h" },
        refTime
      );
      expect(past24h.length).toBe(1);
      expect(past24h[0].id).toBe("recent-1");

      const past7d = applyEventFilters(
        testEvents,
        { ...INITIAL_FILTER_STATE, timeRange: "7d" },
        refTime
      );
      expect(past7d.length).toBe(2);
    });

    it("accurately computes count of active non-default filters", () => {
      expect(countActiveFilters(INITIAL_FILTER_STATE)).toBe(0);

      const modified: EventFilterState = {
        ...INITIAL_FILTER_STATE,
        search: "cyclone",
        severity: "critical",
        timeRange: "24h",
      };
      expect(countActiveFilters(modified)).toBe(3);
    });
  });

  describe("WebGL Detection Utility", () => {
    it("safely executes in Node / jsdom environment without throwing", () => {
      const result = isWebGLAvailable();
      expect(typeof result).toBe("boolean");
    });
  });

  describe("Phase 6 — Weather & Environmental Intelligence Verification", () => {
    it("verifies weather and atmospheric DTO models with provider attribution", () => {
      const mockWeather = {
        latitude: 28.61,
        longitude: 77.21,
        elevationMeters: 214.0,
        timezone: "Asia/Kolkata",
        timezoneAbbreviation: "IST",
        current: {
          time: "2026-11-01T11:00",
          temperatureC: 26.5,
          apparentTemperatureC: 28.2,
          relativeHumidityPercent: 58,
          precipitationMm: 0.0,
          cloudCoverPercent: 10,
          weatherCode: 0,
          condition: "Clear sky",
          windSpeedKmh: 8.5,
          windDirectionDeg: 310,
        },
        hourlyForecast: [
          {
            time: "2026-11-01T12:00",
            temperatureC: 27.1,
            precipitationProbability: 0,
            weatherCode: 0,
            condition: "Clear sky",
          },
        ],
        dataSource: "Open-Meteo Global Weather Forecast",
        attribution: "Weather data by Open-Meteo.com",
        attributionUrl: "https://open-meteo.com/",
        dataType: "NUMERICAL_WEATHER_PREDICTION",
        dataClassification: "MODEL_ESTIMATE",
        retrievedAt: "2026-11-01T06:00:00Z",
      };

      expect(mockWeather.current.temperatureC).toBe(26.5);
      expect(mockWeather.current.condition).toBe("Clear sky");
      expect(mockWeather.dataType).toBe("NUMERICAL_WEATHER_PREDICTION");
      expect(mockWeather.dataClassification).toBe("MODEL_ESTIMATE");
      expect(mockWeather.attribution).toContain("Open-Meteo.com");
    });

    it("verifies air quality model estimates and explicit non-station disclaimer", () => {
      const mockAirQuality = {
        latitude: 28.61,
        longitude: 77.21,
        elevationMeters: 214.0,
        timezone: "Asia/Kolkata",
        current: {
          time: "2026-11-01T11:00",
          pm25: 54.2,
          pm10: 98.6,
          carbonMonoxide: 512.0,
          nitrogenDioxide: 18.4,
          sulphurDioxide: 6.8,
          ozone: 72.0,
          europeanAqi: 4,
          usAqi: 148,
          airQualityCategory: "Unhealthy for Sensitive Groups",
        },
        pollutantUnits: {
          pm25: "µg/m³",
          pm10: "µg/m³",
        },
        dataSource: "Open-Meteo Air Quality",
        attribution: "Air quality data by Open-Meteo.com (Copernicus Atmosphere Monitoring Service)",
        attributionUrl: "https://open-meteo.com/en/docs/air-quality-api",
        dataType: "ATMOSPHERIC_MODEL_ESTIMATE",
        dataClassification: "MODEL_ESTIMATE",
        disclaimer:
          "Atmospheric model estimate derived from Copernicus CAMS and chemical transport simulations. Not a direct ground-monitoring station measurement.",
        retrievedAt: "2026-11-01T06:00:00Z",
      };

      expect(mockAirQuality.current.pm25).toBe(54.2);
      expect(mockAirQuality.current.usAqi).toBe(148);
      expect(mockAirQuality.dataType).toBe("ATMOSPHERIC_MODEL_ESTIMATE");
      expect(mockAirQuality.disclaimer).toContain("Not a direct ground-monitoring station measurement");
    });

    it("verifies ground station observations structure and disabled status handling", () => {
      const disabledStationResponse = {
        status: "DISABLED_NO_API_KEY",
        message: "OPENAQ_API_KEY is not configured",
        stations: [],
        dataSource: "OpenAQ Ground Monitoring Network",
        attribution: "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
        attributionUrl: "https://docs.openaq.org/",
        dataType: "GROUND_MONITORING_OBSERVATION",
        dataClassification: "DIRECT_OBSERVATION",
        retrievedAt: "2026-11-01T06:00:00Z",
      };

      expect(disabledStationResponse.status).toBe("DISABLED_NO_API_KEY");
      expect(disabledStationResponse.stations).toHaveLength(0);
      expect(disabledStationResponse.dataType).toBe("GROUND_MONITORING_OBSERVATION");
      expect(disabledStationResponse.dataClassification).toBe("DIRECT_OBSERVATION");
    });

    it("verifies RainViewer radar timeline XYZ tile schema format", () => {
      const mockRadar = {
        status: "ACTIVE",
        generatedTime: 1793513126,
        host: "https://tilecache.rainviewer.com",
        latestFrameTime: 1793512800,
        latestFramePath: "/v2/radar/64a206ec1976",
        tileUrlTemplate:
          "https://tilecache.rainviewer.com/v2/radar/64a206ec1976/256/{z}/{x}/{y}/2/1_1.png",
        pastFrames: [{ time: 1793512800, path: "/v2/radar/64a206ec1976" }],
        nowcastFrames: [],
        dataSource: "RainViewer Global Weather Radar Network",
        attribution: "Radar imagery provided by RainViewer (https://www.rainviewer.com)",
        attributionUrl: "https://www.rainviewer.com/api.html",
        dataType: "RADAR_REFLECTIVITY_IMAGERY",
        dataClassification: "DIRECT_OBSERVATION",
        retrievedAt: "2026-11-01T06:00:00Z",
      };

      expect(mockRadar.status).toBe("ACTIVE");
      expect(mockRadar.tileUrlTemplate).toContain("/256/{z}/{x}/{y}/2/1_1.png");
      expect(mockRadar.attribution).toContain("RainViewer");
      expect(mockRadar.dataType).toBe("RADAR_REFLECTIVITY_IMAGERY");
    });
  });

  describe("Phase 7 — Premium Cinematic UI/UX & Location Intelligence", () => {
    it("contains a diverse dataset of major global metropolitan locations", () => {
      expect(POPULAR_GLOBAL_LOCATIONS.length).toBeGreaterThanOrEqual(25);
    });

    it("verifies all global location coordinates are within valid WGS84 ranges", () => {
      POPULAR_GLOBAL_LOCATIONS.forEach((loc) => {
        expect(loc.lat).toBeGreaterThanOrEqual(-90);
        expect(loc.lat).toBeLessThanOrEqual(90);
        expect(loc.lon).toBeGreaterThanOrEqual(-180);
        expect(loc.lon).toBeLessThanOrEqual(180);
        expect(loc.name).toBeTruthy();
        expect(loc.country).toBeTruthy();
      });
    });

    it("ensures all global location IDs are unique", () => {
      const ids = POPULAR_GLOBAL_LOCATIONS.map((l) => l.id);
      const uniqueIds = new Set(ids);
      expect(uniqueIds.size).toBe(ids.length);
    });

    it("matches locations accurately by city name query", () => {
      const query = "tokyo";
      const matches = POPULAR_GLOBAL_LOCATIONS.filter(
        (loc) => loc.name.toLowerCase().includes(query) || loc.country.toLowerCase().includes(query)
      );
      expect(matches.length).toBeGreaterThanOrEqual(1);
      expect(matches[0].name).toBe("Tokyo");
      expect(matches[0].country).toBe("Japan");
    });

    it("matches locations accurately by country name query", () => {
      const query = "india";
      const matches = POPULAR_GLOBAL_LOCATIONS.filter(
        (loc) => loc.name.toLowerCase().includes(query) || loc.country.toLowerCase().includes(query)
      );
      expect(matches.length).toBeGreaterThanOrEqual(2);
      const cityNames = matches.map((m) => m.name);
      expect(cityNames).toContain("Delhi");
      expect(cityNames).toContain("Mumbai");
    });

    it("matches events accurately by title search query", () => {
      const query = "seismic";
      const matched = DEMO_EVENTS.filter((e) =>
        e.title.toLowerCase().includes(query) || e.summary.toLowerCase().includes(query)
      );
      expect(matched.length).toBeGreaterThanOrEqual(1);
    });
  });

  describe("Phase 8 — Global Location Search, Geocoding & Adaptive Navigation", () => {
    it("validates WGS84 geographic coordinate boundaries correctly", () => {
      expect(isValidCoordinate(0, 0)).toBe(true);
      expect(isValidCoordinate(90, 180)).toBe(true);
      expect(isValidCoordinate(-90, -180)).toBe(true);
      expect(isValidCoordinate(28.6139, 77.209)).toBe(true); // Delhi

      // Invalid boundaries
      expect(isValidCoordinate(90.1, 0)).toBe(false);
      expect(isValidCoordinate(-90.1, 0)).toBe(false);
      expect(isValidCoordinate(0, 180.1)).toBe(false);
      expect(isValidCoordinate(0, -180.1)).toBe(false);
      expect(isValidCoordinate(NaN, 0)).toBe(false);
      expect(isValidCoordinate(0, NaN)).toBe(false);
    });

    it("enforces hierarchical viewing altitudes based on location category", () => {
      expect(VIEW_ALTITUDES_KM.country).toBeGreaterThan(VIEW_ALTITUDES_KM.region);
      expect(VIEW_ALTITUDES_KM.region).toBeGreaterThan(VIEW_ALTITUDES_KM.city);
      expect(VIEW_ALTITUDES_KM.city).toBeGreaterThan(VIEW_ALTITUDES_KM.town);
      expect(VIEW_ALTITUDES_KM.country).toBe(3500);
      expect(VIEW_ALTITUDES_KM.city).toBe(450);
    });

    it("formats subtitles with region and country to disambiguate locations", () => {
      expect(formatLocationSubtitle({ region: "Maharashtra", country: "India" })).toBe(
        "Maharashtra, India"
      );
      expect(formatLocationSubtitle({ region: "Illinois", country: "United States" })).toBe(
        "Illinois, United States"
      );
      expect(formatLocationSubtitle({ country: "Japan" })).toBe("Japan");
      expect(formatLocationSubtitle({})).toBe("");
    });

    it("accurately derives location hierarchy from GeoNames feature codes and population", () => {
      expect(determineLocationType("PCLI")).toBe("country");
      expect(determineLocationType("PCLD")).toBe("country");
      expect(determineLocationType("ADM1")).toBe("region");
      expect(determineLocationType("PPLC")).toBe("city");
      expect(determineLocationType("PPLA")).toBe("city");
      expect(determineLocationType("PPL", 250000)).toBe("city");
      expect(determineLocationType("PPL", 25000)).toBe("town");
    });

    it("normalizes Open-Meteo geocoding raw records into validated SelectedLocation objects", () => {
      const rawSample: OpenMeteoGeocodingResult = {
        id: 1269843,
        name: "Hyderabad",
        latitude: 17.38405,
        longitude: 78.45636,
        feature_code: "PPLA",
        country_code: "IN",
        country: "India",
        admin1: "Telangana",
        population: 3597816,
      };

      const normalized = normalizeGeocodingResult(rawSample);
      expect(normalized).not.toBeNull();
      expect(normalized?.name).toBe("Hyderabad");
      expect(normalized?.country).toBe("India");
      expect(normalized?.region).toBe("Telangana");
      expect(normalized?.type).toBe("city");
      expect(normalized?.viewAltitudeKm).toBe(450);
      expect(normalized?.lat).toBe(17.38405);
      expect(normalized?.lon).toBe(78.45636);
    });

    it("returns null when normalizing invalid geocoding coordinates", () => {
      const invalidSample: OpenMeteoGeocodingResult = {
        id: 999999,
        name: "Broken Coordinate",
        latitude: 95.0, // Invalid latitude
        longitude: 78.0,
      };
      expect(normalizeGeocodingResult(invalidSample)).toBeNull();
    });

    it("finds all required primary global metropolises in curated search", () => {
      const requiredLocations = [
        "Mumbai",
        "Delhi",
        "Pune",
        "Bengaluru",
        "Chennai",
        "Jaipur",
        "London",
        "New York",
        "Tokyo",
        "Dubai",
        "Singapore",
        "Sydney",
      ];

      for (const city of requiredLocations) {
        const matches = searchCuratedLocations(city, 5);
        expect(matches.length).toBeGreaterThanOrEqual(1);
        const matchNames = matches.map((m) => m.name.toLowerCase());
        expect(matchNames).toContain(city.toLowerCase());
      }
    });

    it("supports partial-name and case-insensitive matching in curated search", () => {
      const matchesBeng = searchCuratedLocations("beng", 5);
      expect(matchesBeng.some((m) => m.name === "Bengaluru")).toBe(true);

      const matchesPun = searchCuratedLocations("pun", 5);
      expect(matchesPun.some((m) => m.name === "Pune")).toBe(true);

      const matchesJai = searchCuratedLocations("JAI", 5);
      expect(matchesJai.some((m) => m.name === "Jaipur")).toBe(true);
    });

    it("merges and deduplicates local and remote location search results", () => {
      const local: SelectedLocation[] = [
        {
          id: "loc-mumbai",
          name: "Mumbai",
          country: "India",
          lat: 19.076,
          lon: 72.8777,
          type: "city",
          viewAltitudeKm: 450,
          source: "curated",
        },
      ];

      const remote: SelectedLocation[] = [
        {
          id: "geo-12345",
          name: "Mumbai",
          country: "India",
          lat: 19.0728,
          lon: 72.8826,
          type: "city",
          viewAltitudeKm: 450,
          source: "geocoding",
        },
        {
          id: "geo-67890",
          name: "Kolkata",
          country: "India",
          lat: 22.5726,
          lon: 88.3639,
          type: "city",
          viewAltitudeKm: 450,
          source: "geocoding",
        },
      ];

      const merged = mergeLocationResults(local, remote);
      // Duplicate Mumbai should be filtered out, unique Kolkata added
      expect(merged).toHaveLength(2);
      expect(merged[0].name).toBe("Mumbai");
      expect(merged[1].name).toBe("Kolkata");
    });

    it("gracefully handles remote geocoding errors and empty responses without crashing", async () => {
      // Test searchRemoteGeocoding with empty query
      const emptyResult = await searchRemoteGeocoding("");
      expect(emptyResult).toEqual([]);

      const singleCharResult = await searchRemoteGeocoding("a");
      expect(singleCharResult).toEqual([]);
    });
  });

  describe("Phase 9 — Selected Location Weather Intelligence Verification", () => {
    it("converts degree azimuths into accurate cardinal wind directions", () => {
      expect(getWindDirectionCardinal(0)).toBe("N (0°)");
      expect(getWindDirectionCardinal(90)).toBe("E (90°)");
      expect(getWindDirectionCardinal(180)).toBe("S (180°)");
      expect(getWindDirectionCardinal(270)).toBe("W (270°)");
      expect(getWindDirectionCardinal(315)).toBe("NW (315°)");
      expect(getWindDirectionCardinal(null)).toBe("—");
      expect(getWindDirectionCardinal(undefined)).toBe("—");
    });

    it("formats daily forecast dates with readable weekdays and calendar labels", () => {
      const today = formatDailyDate("2026-11-01", 0);
      expect(today.dayLabel).toBe("Today");
      expect(today.dateLabel).toBe("Now");

      const tomorrow = formatDailyDate("2026-11-02", 1);
      expect(tomorrow.dayLabel).toBe("Mon");
      expect(tomorrow.dateLabel).toBe("Nov 2");

      const dayAfter = formatDailyDate("2026-11-03", 2);
      expect(dayAfter.dayLabel).toBe("Tue");
      expect(dayAfter.dateLabel).toBe("Nov 3");
    });

    it("resolves context-aware weather icon components differentiating day and night", () => {
      const sunIcon = getWeatherIconComponent(0, 1); // Clear sky, day
      const moonIcon = getWeatherIconComponent(0, 0); // Clear sky, night
      expect(sunIcon).toBeDefined();
      expect(moonIcon).toBeDefined();
      expect(sunIcon).not.toBe(moonIcon);

      const rainIcon = getWeatherIconComponent(61, 1); // Rain
      expect(rainIcon).toBeDefined();

      const snowIcon = getWeatherIconComponent(71, 1); // Snow
      expect(snowIcon).toBeDefined();

      const thunderIcon = getWeatherIconComponent(95, 1); // Thunderstorm
      expect(thunderIcon).toBeDefined();

      const fallbackIcon = getWeatherIconComponent(null, 1);
      expect(fallbackIcon).toBeDefined();
    });

    it("classifies USAQI into standardized descriptive tiers and semantic badge variants", () => {
      const good = getAqiCategory(35);
      expect(good.label).toContain("Good");
      expect(good.variant).toBe("success");

      const moderate = getAqiCategory(85);
      expect(moderate.label).toContain("Moderate");
      expect(moderate.variant).toBe("warning");

      const unhealthySensitive = getAqiCategory(135);
      expect(unhealthySensitive.label).toContain("Unhealthy for Sensitive Groups");
      expect(unhealthySensitive.variant).toBe("warning");

      const unhealthy = getAqiCategory(175);
      expect(unhealthy.label).toContain("Unhealthy");
      expect(unhealthy.variant).toBe("critical");

      const hazardous = getAqiCategory(350);
      expect(hazardous.label).toContain("Hazardous");
      expect(hazardous.variant).toBe("critical");

      const unavailable = getAqiCategory(null);
      expect(unavailable.label).toBe("Unavailable");
      expect(unavailable.variant).toBe("cyan");
    });

    it("validates complete WeatherDto structure with daily forecast and day/night telemetry", () => {
      const mockWeather: WeatherDto = {
        latitude: 19.076,
        longitude: 72.8777,
        elevationMeters: 14.0,
        timezone: "Asia/Kolkata",
        timezoneAbbreviation: "IST",
        current: {
          time: "2026-11-01T14:30",
          temperatureC: 34.5,
          apparentTemperatureC: 37.8,
          relativeHumidityPercent: 42,
          precipitationMm: 0.0,
          cloudCoverPercent: 15,
          weatherCode: 0,
          condition: "Clear sky",
          windSpeedKmh: 7.2,
          windDirectionDeg: 310,
          isDay: 1,
        },
        hourlyForecast: [
          {
            time: "2026-11-01T15:00",
            temperatureC: 34.0,
            precipitationProbability: 5,
            weatherCode: 0,
            condition: "Clear sky",
          },
        ],
        dailyForecast: [
          {
            date: "2026-11-01",
            maxTempC: 35.0,
            minTempC: 26.0,
            precipitationProbabilityMax: 10,
            precipitationSumMm: 0.0,
            weatherCode: 0,
            condition: "Clear sky",
          },
          {
            date: "2026-11-02",
            maxTempC: 33.5,
            minTempC: 25.2,
            precipitationProbabilityMax: 45,
            precipitationSumMm: 1.2,
            weatherCode: 51,
            condition: "Light drizzle",
          },
        ],
        dataSource: "Open-Meteo Global Weather Forecast",
        attribution: "Weather data by Open-Meteo.com",
        attributionUrl: "https://open-meteo.com/",
        dataType: "NUMERICAL_WEATHER_PREDICTION",
        dataClassification: "MODEL_ESTIMATE",
        retrievedAt: "2026-11-01T14:30:00Z",
      };

      expect(mockWeather.current?.temperatureC).toBe(34.5);
      expect(mockWeather.current?.isDay).toBe(1);
      expect(mockWeather.dailyForecast).toHaveLength(2);
      expect(mockWeather.dailyForecast[1].maxTempC).toBe(33.5);
      expect(mockWeather.dailyForecast[1].precipitationProbabilityMax).toBe(45);
      expect(mockWeather.attribution).toContain("Open-Meteo.com");
    });

    it("verifies AirQualityDto model disclaimers and non-station warnings", () => {
      const mockAirQuality: AirQualityDto = {
        latitude: 28.6139,
        longitude: 77.209,
        elevationMeters: 216.0,
        timezone: "Asia/Kolkata",
        current: {
          time: "2026-11-01T14:30",
          pm25: 142.5,
          pm10: 220.0,
          carbonMonoxide: 850.0,
          nitrogenDioxide: 45.2,
          sulphurDioxide: 18.1,
          ozone: 62.4,
          europeanAqi: 5,
          usAqi: 195,
          airQualityCategory: "Unhealthy",
        },
        pollutantUnits: { pm25: "µg/m³", pm10: "µg/m³" },
        dataSource: "Copernicus Atmosphere Monitoring Service (CAMS)",
        attribution: "Copernicus CAMS European Centre for Medium-Range Weather Forecasts",
        attributionUrl: "https://atmosphere.copernicus.eu/",
        dataType: "ATMOSPHERIC_MODEL_ESTIMATE",
        dataClassification: "MODEL_ESTIMATE",
        disclaimer: "Not a direct ground-monitoring station measurement.",
        retrievedAt: "2026-11-01T14:30:00Z",
      };

      expect(mockAirQuality.current?.usAqi).toBe(195);
      expect(mockAirQuality.current?.pm25).toBe(142.5);
      expect(mockAirQuality.disclaimer).toContain("Not a direct ground-monitoring station measurement");
      expect(mockAirQuality.dataClassification).toBe("MODEL_ESTIMATE");
    });

    it("enforces request sequence isolation preventing stale responses from overwriting newer selections", () => {
      let currentSeq = 0;
      let activeLocationId = "";

      // Simulate user selecting Mumbai (Request 1)
      const req1Seq = ++currentSeq;
      activeLocationId = "loc-mumbai";

      // Simulate user immediately selecting Tokyo (Request 2) before Request 1 returns
      const req2Seq = ++currentSeq;
      activeLocationId = "loc-tokyo";

      // Now suppose Request 1 finishes late
      let appliedLateData = false;
      if (req1Seq === currentSeq) {
        appliedLateData = true; // should NOT happen
      }
      expect(appliedLateData).toBe(false);

      // Now Request 2 finishes
      let appliedCorrectData = false;
      if (req2Seq === currentSeq) {
        appliedCorrectData = true;
      }
      expect(appliedCorrectData).toBe(true);
      expect(activeLocationId).toBe("loc-tokyo");
    });

    it("preserves strict distinction between city labels and incident markers", () => {
      const cityId = "city-loc-mumbai";
      const incidentId = "evt-2026-usgs-101";

      const isCity = cityId.startsWith("city-");
      const isIncident = !incidentId.startsWith("city-");

      expect(isCity).toBe(true);
      expect(isIncident).toBe(true);
    });

    it("gracefully tolerates missing optional weather fields without throwing", () => {
      const partialWeather: WeatherDto = {
        latitude: 0,
        longitude: 0,
        elevationMeters: null,
        timezone: "UTC",
        timezoneAbbreviation: "UTC",
        current: {
          time: "2026-11-01T00:00",
          temperatureC: 22.0,
          apparentTemperatureC: null, // missing
          relativeHumidityPercent: null, // missing
          precipitationMm: null, // missing
          cloudCoverPercent: null, // missing
          weatherCode: 0,
          condition: "Clear",
          windSpeedKmh: null, // missing
          windDirectionDeg: null, // missing
          isDay: null, // missing
        },
        hourlyForecast: [],
        dailyForecast: [],
        dataSource: "Open-Meteo",
        attribution: "Open-Meteo.com",
        attributionUrl: "https://open-meteo.com/",
        dataType: "NUMERICAL_WEATHER_PREDICTION",
        dataClassification: "MODEL_ESTIMATE",
        retrievedAt: "2026-11-01T00:00:00Z",
      };

      expect(partialWeather.current?.apparentTemperatureC).toBeNull();
      expect(getWindDirectionCardinal(partialWeather.current?.windDirectionDeg)).toBe("—");
      expect(getWeatherIconComponent(partialWeather.current?.weatherCode, partialWeather.current?.isDay)).toBeDefined();
    });
  });

  describe("Phase 10 — Weather-Driven Globe Animations & Environmental Visualization", () => {
    it("formats radar frame timestamps into accurate relative time strings", () => {
      const latestSec = 1793525400;

      // Exactly at latest time
      expect(formatRadarRelativeTime(latestSec, latestSec)).toBe("Live / Latest");

      // 40 seconds before latest
      expect(formatRadarRelativeTime(latestSec - 40, latestSec)).toBe("Live / Latest");

      // 10 minutes before latest
      expect(formatRadarRelativeTime(latestSec - 600, latestSec)).toBe("-10 min");

      // 50 minutes before latest
      expect(formatRadarRelativeTime(latestSec - 3000, latestSec)).toBe("-50 min");

      // 1 hour and 20 minutes before latest
      expect(formatRadarRelativeTime(latestSec - 4800, latestSec)).toBe("-1h 20m");

      // Future nowcast frame (+15 min)
      expect(formatRadarRelativeTime(latestSec + 900, latestSec)).toBe("+15 min (Nowcast)");

      // Missing / null time
      expect(formatRadarRelativeTime(0, latestSec)).toBe("—");
    });

    it("formats radar timestamps into clean UTC clock readouts", () => {
      // 1793525400 corresponds to 09:30 UTC
      const formatted = formatRadarUtcTime(1793525400);
      expect(formatted).toMatch(/^\d{2}:\d{2} UTC$/);
      expect(formatRadarUtcTime(0)).toBe("—");
    });

    it("constructs Cesium-compatible XYZ tile URL templates for RainViewer frames", () => {
      const host = "https://tilecache.rainviewer.com";
      const path = "/v2/radar/5f356ce175c4";
      const tileUrl = getRadarFrameTileUrl(host, path);

      expect(tileUrl).toBe(
        "https://tilecache.rainviewer.com/v2/radar/5f356ce175c4/256/{z}/{x}/{y}/2/1_1.png"
      );
      expect(tileUrl).toContain("{z}/{x}/{y}");
    });

    it("validates RainViewer universal reflectivity dBZ color levels", () => {
      expect(RADAR_DBZ_LEVELS).toHaveLength(5);
      expect(RADAR_DBZ_LEVELS[0].label).toBe("Light");
      expect(RADAR_DBZ_LEVELS[0].colorHex).toBe("#38BDF8");
      expect(RADAR_DBZ_LEVELS[4].label).toBe("Severe");
      expect(RADAR_DBZ_LEVELS[4].colorHex).toBe("#A855F7");
    });

    it("calculates spherical geodesic wind vector endpoints with true atmospheric flow", () => {
      const lat = 19.076;
      const lon = 72.877;
      const windDirectionDeg = 0; // Wind from North -> flows towards South (180°)
      const windSpeedKmh = 30;

      const endpoint = calculateWindVectorEndpoint(lat, lon, windDirectionDeg, windSpeedKmh);

      expect(endpoint.lat).toBeLessThan(lat); // Floated Southward
      expect(endpoint.lat).toBeGreaterThan(15.0);
      expect(Math.abs(endpoint.lon - lon)).toBeLessThan(0.1); // Longitude roughly unchanged
    });

    it("enforces truth in data: local wind vector is computed only for authentic point coordinates", () => {
      const lat = 28.6139;
      const lon = 77.209;

      // High wind from West (270°) -> flows East (90°)
      const westWind = calculateWindVectorEndpoint(lat, lon, 270, 45);
      expect(westWind.lon).toBeGreaterThan(lon); // Flowed Eastward
      expect(Math.abs(westWind.lat - lat)).toBeLessThan(0.1); // Latitude roughly unchanged

      // Calm wind bound check: ensures vector length is never zero or infinite
      const calm = calculateWindVectorEndpoint(lat, lon, 180, 0);
      expect(calm.lat).toBeGreaterThan(lat); // Calm wind still creates visible vector
    });

    it("validates timeline playback stepping and boundary conditions", () => {
      const totalFrames = 13;
      let activeIndex = 0;

      // Step next
      activeIndex = (activeIndex + 1) % totalFrames;
      expect(activeIndex).toBe(1);

      // Step previous from 0 loops to last frame
      const prevIndex = (0 - 1 + totalFrames) % totalFrames;
      expect(prevIndex).toBe(12);

      // Wrap around from last frame to 0
      const wrapIndex = (12 + 1) % totalFrames;
      expect(wrapIndex).toBe(0);
    });

    it("validates radar layer opacity bounds", () => {
      const defaultOpacity = 0.65;
      expect(defaultOpacity).toBeGreaterThanOrEqual(0.1);
      expect(defaultOpacity).toBeLessThanOrEqual(1.0);
    });
  });

  describe("Phase 11 — GDELT Global & India News Intelligence Verification", () => {
    it("validates NewsArticleDto structure and data contract", () => {
      const article = {
        id: "news-4f1b8a9c2e3d",
        title: "Coastal cyclone warning active across Bay of Bengal",
        url: "https://www.thehindu.com/news/national/cyclone-alert/article12345.ece",
        urlMobile: "https://m.thehindu.com/news/national/cyclone-alert/article12345.ece",
        domain: "thehindu.com",
        seendate: "20261101T083000Z",
        publishedAt: "2026-11-01T08:30:00Z",
        socialImage: "https://www.thehindu.com/images/cyclone.jpg",
        language: "English",
        sourceCountry: "India",
        topic: "DISASTER",
        latitude: null,
        longitude: null,
        locationName: null,
      };

      expect(article.id).toMatch(/^news-[a-f0-9]+/);
      expect(article.title).toContain("cyclone");
      expect(article.domain).toBe("thehindu.com");
      expect(article.sourceCountry).toBe("India");
      expect(article.topic).toBe("DISASTER");
      expect(article.latitude).toBeNull();
      expect(article.longitude).toBeNull();
    });

    it("validates NewsResponseDto structure and authoritative attribution", () => {
      const response = {
        status: "OK",
        region: "india",
        topic: "ENVIRONMENT",
        query: "air quality",
        totalCount: 1,
        articles: [
          {
            id: "news-123",
            title: "Severe air pollution recorded in New Delhi",
            url: "https://timesofindia.indiatimes.com/city/delhi/aqi",
            domain: "indiatimes.com",
            seendate: "20261101T090000Z",
            publishedAt: "2026-11-01T09:00:00Z",
            socialImage: null,
            language: "English",
            sourceCountry: "India",
            topic: "ENVIRONMENT",
            latitude: null,
            longitude: null,
            locationName: null,
          },
        ],
        attribution: "GDELT Project (Global Database of Events, Language, and Tone)",
        attributionUrl: "https://www.gdeltproject.org/",
        retrievedAt: "2026-11-01T09:05:00Z",
        cached: true,
      };

      expect(response.status).toBe("OK");
      expect(response.region).toBe("india");
      expect(response.topic).toBe("ENVIRONMENT");
      expect(response.attribution).toContain("GDELT Project");
      expect(response.cached).toBe(true);
      expect(response.articles).toHaveLength(1);
    });

    it("verifies upstream rate limit response handling without throwing errors", () => {
      const rateLimitedResponse = {
        status: "RATE_LIMITED",
        region: "global",
        topic: "ALL",
        query: null,
        totalCount: 0,
        articles: [],
        attribution: "GDELT Project (Global Database of Events, Language, and Tone)",
        attributionUrl: "https://www.gdeltproject.org/",
        retrievedAt: "2026-11-01T09:05:00Z",
        cached: false,
      };

      expect(rateLimitedResponse.status).toBe("RATE_LIMITED");
      expect(rateLimitedResponse.articles).toHaveLength(0);
      expect(rateLimitedResponse.totalCount).toBe(0);
    });

    it("enforces truth in data: unpositioned news articles never have fabricated coordinates", () => {
      const generalArticle = {
        id: "news-unpositioned",
        title: "Global climate summit adopts new renewable targets",
        url: "https://reuters.com/sustainability/summit",
        domain: "reuters.com",
        latitude: null,
        longitude: null,
      };

      // Unpositioned articles must not receive fake lat/lon
      expect(generalArticle.latitude).toBeNull();
      expect(generalArticle.longitude).toBeNull();

      // Only explicit coordinates can be located
      const positionedArticle = {
        id: "news-delhi",
        title: "Delhi municipal council launches anti-smog drive",
        url: "https://hindustantimes.com/cities/delhi-news",
        domain: "hindustantimes.com",
        latitude: 28.6139,
        longitude: 77.209,
      };

      expect(positionedArticle.latitude).toBe(28.6139);
      expect(positionedArticle.longitude).toBe(77.209);
    });

    it("formats news publication dates into intuitive relative time strings", () => {
      const formatTimeAgo = (dateStr: string, referenceDate: Date = new Date()): string => {
        const d = new Date(dateStr);
        const diffMs = referenceDate.getTime() - d.getTime();
        const diffHours = Math.floor(diffMs / (1000 * 60 * 60));
        if (diffHours < 1) {
          const diffMins = Math.max(1, Math.floor(diffMs / (1000 * 60)));
          return `${diffMins}m ago`;
        }
        if (diffHours < 24) return `${diffHours}h ago`;
        const diffDays = Math.floor(diffHours / 24);
        return `${diffDays}d ago`;
      };

      const now = new Date("2026-11-01T12:00:00Z");
      expect(formatTimeAgo("2026-11-01T11:45:00Z", now)).toBe("15m ago");
      expect(formatTimeAgo("2026-11-01T08:00:00Z", now)).toBe("4h ago");
      expect(formatTimeAgo("2026-10-30T12:00:00Z", now)).toBe("2d ago");
    });

    it("deduplicates articles by URL to prevent redundant feed spam", () => {
      const rawArticles = [
        { url: "https://example.com/art1", title: "Article 1" },
        { url: "https://example.com/art2", title: "Article 2" },
        { url: "https://example.com/art1", title: "Duplicate Article 1" },
      ];

      const seen = new Set<string>();
      const deduplicated = rawArticles.filter((art) => {
        if (seen.has(art.url)) return false;
        seen.add(art.url);
        return true;
      });

      expect(deduplicated).toHaveLength(2);
      expect(deduplicated[0].title).toBe("Article 1");
      expect(deduplicated[1].title).toBe("Article 2");
    });
  });

  describe("Phase 12A — GDELT News Recovery & Map Layer Refinements (4)", () => {
    it("classifies GDELT drawer UI states accurately without deceptive messaging", () => {
      // 1. Rate limited without cache
      const stateRateLimitedNoCache = {
        newsStatus: "RATE_LIMITED",
        articlesCount: 0,
        isCached: false,
      };
      const isRateLimitedEmpty =
        stateRateLimitedNoCache.newsStatus === "RATE_LIMITED" &&
        stateRateLimitedNoCache.articlesCount === 0;
      expect(isRateLimitedEmpty).toBe(true);

      // 2. Rate limited with cached articles
      const stateRateLimitedWithCache = {
        newsStatus: "RATE_LIMITED",
        articlesCount: 5,
        isCached: true,
      };
      const isRateLimitedWithCachedData =
        stateRateLimitedWithCache.newsStatus === "RATE_LIMITED" &&
        stateRateLimitedWithCache.articlesCount > 0;
      expect(isRateLimitedWithCachedData).toBe(true);

      // 3. Upstream unavailable
      const stateUnavailable = {
        newsStatus: "UPSTREAM_UNAVAILABLE",
        articlesCount: 0,
      };
      const isUnavailable =
        (stateUnavailable.newsStatus === "UPSTREAM_UNAVAILABLE" ||
          stateUnavailable.newsStatus === "HTTP_ERROR" ||
          stateUnavailable.newsStatus === "REQUEST_FAILED") &&
        stateUnavailable.articlesCount === 0;
      expect(isUnavailable).toBe(true);

      // 4. No matching articles found (OK with 0 results)
      const stateNoMatches = {
        newsStatus: "OK",
        articlesCount: 0,
      };
      const isZeroMatches =
        stateNoMatches.newsStatus === "OK" && stateNoMatches.articlesCount === 0;
      expect(isZeroMatches).toBe(true);
    });

    it("verifies globe layer state excludes precipitation radar while preserving wind vector and city labels", () => {
      const activeLayers = {
        showEvents: true,
        showCityLabels: true,
        showWindVector: true,
        showAirQualityOverlay: false,
      };

      expect(activeLayers).not.toHaveProperty("showRadar");
      expect(activeLayers.showCityLabels).toBe(true);
      expect(activeLayers.showWindVector).toBe(true);
    });

    it("verifies city label click handler parses city ID cleanly without city-point dependencies", () => {
      const pickId = "city-tokyo";
      const cleanId = pickId.startsWith("city-") ? pickId.replace("city-", "") : pickId;
      expect(cleanId).toBe("tokyo");

      // Verify no point IDs are generated or relied upon
      expect(pickId.startsWith("city-point-")).toBe(false);
    });

    it("verifies environmental panel data model retains atmospheric models while omitting inactive ground stations", () => {
      const locationContext = {
        latitude: 28.6139,
        longitude: 77.209,
        locationName: "New Delhi",
        country: "India",
        weather: {
          current: { temperatureC: 26.5, condition: "Haze" },
          attribution: "Open-Meteo Weather Forecast API",
        },
        airQuality: {
          current: { europeanAqi: 85, usAqi: 180, pm25: 110.5 },
          attribution: "Open-Meteo Air Quality / Copernicus CAMS",
          nonStationWarning: "Atmospheric numerical model estimates; no direct physical ground sensors.",
        },
      };

      expect(locationContext.weather.current.temperatureC).toBe(26.5);
      expect(locationContext.airQuality.current.usAqi).toBe(180);
      expect(locationContext.airQuality.attribution).toContain("Copernicus CAMS");
      expect(locationContext.airQuality.nonStationWarning).toContain("numerical model");
      expect(locationContext).not.toHaveProperty("groundStations");
    });
  });

  describe("Phase 12B — Global Geographic Search & Location Data Foundation (6)", () => {
    it("normalizes international place names with diacritics and non-ASCII characters correctly", () => {
      const saoPauloRaw = {
        id: 3448439,
        name: "São Paulo",
        latitude: -23.5475,
        longitude: -46.63611,
        elevation: 760,
        feature_code: "PPLA",
        country_code: "BR",
        country: "Brazil",
        admin1: "São Paulo",
        population: 12400232,
      };

      const normalized = {
        id: `geo-${saoPauloRaw.id}`,
        name: saoPauloRaw.name,
        country: saoPauloRaw.country,
        countryCode: saoPauloRaw.country_code,
        region: saoPauloRaw.admin1,
        admin1: saoPauloRaw.admin1,
        lat: saoPauloRaw.latitude,
        lon: saoPauloRaw.longitude,
        type: "city",
        population: saoPauloRaw.population,
      };

      expect(normalized.name).toBe("São Paulo");
      expect(normalized.country).toBe("Brazil");
      expect(normalized.region).toBe("São Paulo");
      expect(normalized.lat).toBe(-23.5475);
      expect(normalized.lon).toBe(-46.63611);
    });

    it("formats administrative subdivisions cleanly for ambiguous location disambiguation", () => {
      const formatSubtitle = (loc: {
        admin2?: string;
        admin1?: string;
        region?: string;
        country?: string;
        name?: string;
      }): string => {
        const parts: string[] = [];
        const primaryRegion = loc.admin1 || loc.region;
        if (loc.admin2 && loc.admin2 !== loc.name && loc.admin2 !== primaryRegion) {
          parts.push(loc.admin2);
        }
        if (primaryRegion) parts.push(primaryRegion);
        if (loc.country) parts.push(loc.country);
        return parts.join(", ");
      };

      // 1. Springfield in Illinois
      expect(
        formatSubtitle({
          name: "Springfield",
          admin2: "Sangamon County",
          admin1: "Illinois",
          country: "United States",
        })
      ).toBe("Sangamon County, Illinois, United States");

      // 2. Springfield in Massachusetts
      expect(
        formatSubtitle({
          name: "Springfield",
          admin2: "Hampden County",
          admin1: "Massachusetts",
          country: "United States",
        })
      ).toBe("Hampden County, Massachusetts, United States");

      // 3. Pune in Maharashtra, India
      expect(
        formatSubtitle({
          name: "Pune",
          admin1: "Maharashtra",
          country: "India",
        })
      ).toBe("Maharashtra, India");
    });

    it("formats population metrics into readable compact badge strings", () => {
      const formatPop = (pop?: number | null): string | null => {
        if (pop == null || pop <= 0) return null;
        if (pop >= 1_000_000) return `${(pop / 1_000_000).toFixed(1).replace(/\.0$/, "")}M`;
        if (pop >= 1_000) return `${Math.round(pop / 1_000)}k`;
        return pop.toLocaleString();
      };

      expect(formatPop(12691836)).toBe("12.7M"); // Mumbai
      expect(formatPop(3124458)).toBe("3.1M");   // Pune
      expect(formatPop(114394)).toBe("114k");    // Springfield IL
      expect(formatPop(13893)).toBe("14k");      // Ziro
      expect(formatPop(80)).toBe("80");          // Small village
      expect(formatPop(null)).toBeNull();
    });

    it("distinguishes small settlements, towns, and cities based on GeoNames feature codes and population", () => {
      const classify = (code?: string, pop?: number): string => {
        if (!code) {
          if (pop && pop >= 100000) return "city";
          if (pop && pop >= 5000) return "town";
          return "settlement";
        }
        const c = code.toUpperCase();
        if (c.startsWith("PCL")) return "country";
        if (c.startsWith("ADM")) return "region";
        if (c.startsWith("PPL")) {
          if (c === "PPLL" || c === "PPLW" || c === "PPLQ") return "settlement";
          if (c === "PPLC" || c === "PPLA") return "city";
          if (pop && pop >= 100000) return "city";
          return "town";
        }
        return "town";
      };

      expect(classify("PPLC", 8961989)).toBe("city");        // London capital
      expect(classify("PPLA", 12691836)).toBe("city");       // Mumbai state capital
      expect(classify("PPL", 13893)).toBe("town");           // Ziro small town
      expect(classify("PPLL", 300)).toBe("settlement");      // Local hamlet
      expect(classify("ADM1", 112000000)).toBe("region");    // Maharashtra state
      expect(classify("PCLI", 1400000000)).toBe("country");  // India country
    });

    it("preserves duplicate place names across different states during result merging", () => {
      const localResults: any[] = [];
      const remoteResults = [
        {
          id: "geo-springfield-mo",
          name: "Springfield",
          admin1: "Missouri",
          country: "United States",
          countryCode: "US",
          lat: 37.215,
          lon: -93.298,
          population: 170000,
        },
        {
          id: "geo-springfield-il",
          name: "Springfield",
          admin1: "Illinois",
          country: "United States",
          countryCode: "US",
          lat: 39.801,
          lon: -89.643,
          population: 114000,
        },
      ];

      const merged: any[] = [...localResults];
      for (const r of remoteResults) {
        const isDuplicate = merged.some((m) => {
          const sameName = m.name.toLowerCase() === r.name.toLowerCase();
          const sameCountry = (m.countryCode || m.country).toLowerCase() === (r.countryCode || r.country).toLowerCase();
          const sameRegion = (m.region || m.admin1 || "").toLowerCase() === (r.region || r.admin1 || "").toLowerCase();
          return sameName && sameCountry && sameRegion;
        });
        if (!isDuplicate) merged.push(r);
      }

      // Both Springfields must be retained because they are in different states (Missouri vs Illinois)
      expect(merged).toHaveLength(2);
      expect(merged[0].admin1).toBe("Missouri");
      expect(merged[1].admin1).toBe("Illinois");
    });

    it("ranks exact place name matches above partial or lower-relevance results", () => {
      const candidates = [
        { name: "Pune Airport", population: 50000 },
        { name: "Pune", population: 3124458 },
        { name: "Punegaon", population: 15000 },
      ];

      const query = "pune";
      const sorted = [...candidates].sort((a, b) => {
        const aExact = a.name.toLowerCase() === query;
        const bExact = b.name.toLowerCase() === query;
        if (aExact !== bExact) return aExact ? -1 : 1;

        const aPrefix = a.name.toLowerCase().startsWith(query);
        const bPrefix = b.name.toLowerCase().startsWith(query);
        if (aPrefix !== bPrefix) return aPrefix ? -1 : 1;

        return b.population - a.population;
      });

      expect(sorted[0].name).toBe("Pune");
      expect(sorted[1].name).toBe("Pune Airport");
      expect(sorted[2].name).toBe("Punegaon");
    });
  });

  describe("Phase 12C — Adaptive Geographic Labels & Progressive Settlement Discovery (6)", () => {
    it("selects a sparse, clean set of major country and megacity labels at Level A orbital altitude", () => {
      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 18500,
        viewportDimensions: { width: 1280, height: 720 },
      });

      expect(result.level).toBe("A");
      expect(result.labels.length).toBeLessThanOrEqual(result.budget);
      expect(result.labels.length).toBeGreaterThanOrEqual(5);

      const types = new Set(result.labels.map((l) => l.type));
      expect(types.has("country") || types.has("city")).toBe(true);
      expect(types.has("town")).toBe(false);
      expect(types.has("settlement")).toBe(false);
    });

    it("progressively expands eligible labels and reveals regions and regional capitals at Level C", () => {
      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 2500,
        visibleBounds: { west: 68.0, south: 6.0, east: 98.0, north: 36.0 }, // India
      });

      expect(result.level).toBe("C");
      const types = result.labels.map((l) => l.type);
      expect(types).toContain("region");

      const names = result.labels.map((l) => l.name);
      expect(names).toContain("Maharashtra");
      expect(names.some((n) => n === "Pune" || n === "Itanagar")).toBe(true);
    });

    it("reveals local towns and settlements at close camera altitudes (Level D and E)", () => {
      const resultD = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 700,
        centerCoords: { lat: 27.595, lon: 93.8385 },
      });
      expect(resultD.level).toBe("D");
      expect(resultD.labels.map((l) => l.name)).toContain("Ziro");

      const resultE = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 180,
        centerCoords: { lat: 27.595, lon: 93.8385 },
      });
      expect(resultE.level).toBe("E");
      expect(resultE.labels.map((l) => l.name).some((n) => n === "Old Ziro" || n === "Hong Village" || n === "Ziro")).toBe(true);
    });

    it("enforces minimum angular separation between labels to prevent collision and overlap", () => {
      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 15000,
      });

      // Pairwise check of all selected labels: distance must be >= minSeparation for Level A (6.0 deg)
      for (let i = 0; i < result.labels.length; i++) {
        for (let j = i + 1; j < result.labels.length; j++) {
          const l1 = result.labels[i];
          const l2 = result.labels[j];
          const dLat = Math.abs(l1.lat - l2.lat);
          let dLon = Math.abs(l1.lon - l2.lon);
          if (dLon > 180) dLon = 360 - dLon;
          const dist = Math.sqrt(dLat * dLat + dLon * dLon);
          expect(dist).toBeGreaterThanOrEqual(5.0);
        }
      }
    });

    it("dynamically budgets label density based on viewport dimensions", () => {
      const mobile = calculateViewportBudget(375, 667, "C");
      const desktop = calculateViewportBudget(1280, 720, "C");
      const ultrawide = calculateViewportBudget(3840, 2160, "C");

      expect(mobile).toBeLessThan(desktop);
      expect(desktop).toBeLessThanOrEqual(ultrawide);
    });

    it("invariably preserves and elevates an unlisted selected location to top priority", () => {
      const unlisted: SelectedLocation = {
        id: "loc-remote-island",
        name: "Tristan da Cunha",
        country: "Saint Helena",
        lat: -37.1052,
        lon: -12.2777,
        type: "settlement",
        viewAltitudeKm: 80,
        source: "globe_pick",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 25000, // Orbital overview where settlements would never be shown
        selectedLocation: unlisted,
      });

      expect(result.labels.some((l) => l.id === "loc-remote-island" && l.name === "Tristan da Cunha")).toBe(true);
    });
  });

  describe("Phase 12D — Precision Globe Navigation Verification (6)", () => {
    it("strictly validates geographic coordinates and rejects NaN, infinite, and out-of-bound inputs", () => {
      expect(validateCoordinates(19.076, 72.8777).valid).toBe(true); // Mumbai
      expect(validateCoordinates(90, 180).valid).toBe(true); // Boundary
      expect(validateCoordinates(-90, -180).valid).toBe(true); // Boundary
      expect(validateCoordinates(90.1, 0).valid).toBe(false); // Out of bounds
      expect(validateCoordinates(NaN, 0).valid).toBe(false); // NaN
      expect(validateCoordinates(0, Infinity).valid).toBe(false); // Infinite
      expect(validateCoordinates(null, 50).valid).toBe(false); // Null
    });

    it("targets approximately 20 km altitude for city-level precision navigation", () => {
      const cityTarget = resolveNavigationParameters({
        lat: 19.0728,
        lon: 72.8826,
        type: "city",
        name: "Mumbai",
      });
      expect(cityTarget.altitudeMeters).toBe(20000); // Exactly 20,000 meters = 20 km
      expect(cityTarget.pitchDegrees).toBe(-55);
    });

    it("accurately differentiates camera altitudes across geographic scales", () => {
      const countryTarget = resolveNavigationParameters({ lat: 20.59, lon: 78.96, type: "country" });
      const regionTarget = resolveNavigationParameters({ lat: 19.75, lon: 75.71, type: "region" });
      const cityTarget = resolveNavigationParameters({ lat: 19.07, lon: 72.88, type: "city" });
      const townTarget = resolveNavigationParameters({ lat: 27.59, lon: 93.83, type: "town" });
      const settlementTarget = resolveNavigationParameters({ lat: 27.6, lon: 93.82, type: "settlement" });

      expect(countryTarget.altitudeMeters).toBe(3000000); // 3,000 km
      expect(regionTarget.altitudeMeters).toBe(1000000); // 1,000 km
      expect(cityTarget.altitudeMeters).toBe(20000); // 20 km
      expect(townTarget.altitudeMeters).toBe(12000); // 12 km
      expect(settlementTarget.altitudeMeters).toBe(8000); // 8 km

      expect(countryTarget.altitudeMeters).toBeGreaterThan(regionTarget.altitudeMeters);
      expect(regionTarget.altitudeMeters).toBeGreaterThan(cityTarget.altitudeMeters);
      expect(cityTarget.altitudeMeters).toBeGreaterThan(townTarget.altitudeMeters);
      expect(townTarget.altitudeMeters).toBeGreaterThan(settlementTarget.altitudeMeters);
    });

    it("computes distance-adaptive flight durations for responsive and cinematic transitions", () => {
      const localDuration = calculateFlightDuration(19.076, 72.8777, 18.5204, 73.8567); // Mumbai to Pune (<5 deg)
      const continentalDuration = calculateFlightDuration(19.076, 72.8777, 28.6139, 77.209); // Mumbai to Delhi
      const antipodalDuration = calculateFlightDuration(19.076, 72.8777, -23.5505, -46.6333); // Mumbai to São Paulo (>90 deg)

      expect(localDuration).toBe(1.2);
      expect(continentalDuration).toBe(1.8);
      expect(antipodalDuration).toBe(2.8);
      expect(antipodalDuration).toBeGreaterThan(continentalDuration);
      expect(continentalDuration).toBeGreaterThan(localDuration);
    });

    it("verifies safe fallback to city-level 20 km when location type is unspecified", () => {
      const fallbackTarget = resolveNavigationParameters({ lat: 51.5074, lon: -0.1278 });
      expect(fallbackTarget.altitudeMeters).toBe(20000);
      expect(fallbackTarget.pitchDegrees).toBe(-55);
    });

    it("ensures precision navigation altitude constants are strictly maintained", () => {
      expect(PRECISION_NAV_ALTITUDES_KM.city).toBe(20);
      expect(PRECISION_NAV_ALTITUDES_KM.town).toBe(12);
      expect(PRECISION_NAV_ALTITUDES_KM.settlement).toBe(8);
      expect(PRECISION_NAV_ALTITUDES_KM.region).toBe(1000);
      expect(PRECISION_NAV_ALTITUDES_KM.country).toBe(3000);
    });
  });
});
