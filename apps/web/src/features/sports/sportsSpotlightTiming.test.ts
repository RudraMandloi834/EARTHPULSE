import { describe, expect, it } from "vitest";
import {
  computeRemainingRotationMs,
  nextSportsRetryDelayMs,
  SPORTS_FEED_RETRY_MAX_ATTEMPTS,
} from "./sportsSpotlightTiming";

describe("Sports Spotlight timing helpers", () => {
  it("uses bounded exponential backoff for transient sports feed failures", () => {
    expect(nextSportsRetryDelayMs(0)).toBe(1500);
    expect(nextSportsRetryDelayMs(1)).toBe(3000);
    expect(nextSportsRetryDelayMs(2)).toBe(6000);
    expect(nextSportsRetryDelayMs(3)).toBe(6000);
    expect(nextSportsRetryDelayMs(99)).toBe(6000);
    expect(nextSportsRetryDelayMs(-4)).toBe(1500);
    expect(nextSportsRetryDelayMs(Number.NaN)).toBe(1500);
    expect(SPORTS_FEED_RETRY_MAX_ATTEMPTS).toBe(3);
  });

  it("computes remaining deadline time for pause and resume", () => {
    expect(computeRemainingRotationMs(null, 10_000, 8_000)).toBe(8_000);
    expect(computeRemainingRotationMs(18_000, 10_000, 8_000)).toBe(8_000);
    expect(computeRemainingRotationMs(18_000, 13_500, 8_000)).toBe(4_500);
    expect(computeRemainingRotationMs(18_000, 19_000, 8_000)).toBe(0);
    expect(computeRemainingRotationMs(Number.NaN, 10_000, 8_000)).toBe(8_000);
  });
});
