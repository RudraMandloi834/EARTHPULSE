import { describe, expect, it } from "vitest";
import {
  GLOBE_3G_MIN_DEFER_MS,
  GLOBE_MOBILE_MIN_DEFER_MS,
  GLOBE_SLOW_CONNECTION_MIN_DEFER_MS,
  resolveGlobeDeferral,
} from "./globeLoadPolicy";

describe("globe load deferral policy", () => {
  it("loads desktop viewers without an extra grace delay", () => {
    expect(resolveGlobeDeferral({ innerWidth: 1280, connection: null })).toEqual({
      delayMs: 0,
      requiresManualLoad: false,
    });
  });

  it("holds the Cesium bundle briefly on mobile screens even on fast networks", () => {
    expect(
      resolveGlobeDeferral({ innerWidth: 390, connection: { effectiveType: "4g" } })
    ).toEqual({
      delayMs: GLOBE_MOBILE_MIN_DEFER_MS,
      requiresManualLoad: false,
    });
  });

  it("extends the grace period on 3G and 2G connections", () => {
    expect(
      resolveGlobeDeferral({ innerWidth: 1280, connection: { effectiveType: "3g" } })
        .delayMs
    ).toBe(GLOBE_3G_MIN_DEFER_MS);
    expect(
      resolveGlobeDeferral({ innerWidth: 390, connection: { effectiveType: "2g" } })
        .delayMs
    ).toBe(GLOBE_SLOW_CONNECTION_MIN_DEFER_MS);
  });

  it("keeps Save-Data visitors in manual opt-in mode", () => {
    expect(
      resolveGlobeDeferral({
        innerWidth: 390,
        connection: { saveData: true, effectiveType: "4g" },
      })
    ).toEqual({
      delayMs: 0,
      requiresManualLoad: true,
    });
  });
});
