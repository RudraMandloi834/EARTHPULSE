import { describe, expect, it } from "vitest";
import { buildSportsBackendUrl, isAllowedSportsPath } from "./sportsProxy";

describe("sports proxy allow-list", () => {
  it("allows the read-only spotlight endpoint", () => {
    expect(isAllowedSportsPath(["spotlight"])).toBe(true);
  });

  it("rejects any other sports path", () => {
    expect(isAllowedSportsPath([])).toBe(false);
    expect(isAllowedSportsPath(["admin"])).toBe(false);
    expect(isAllowedSportsPath(["crawl"])).toBe(false);
    expect(isAllowedSportsPath(["spotlight", "extra", "deeper"])).toBe(false);
  });

  it("rejects traversal and control characters in a segment", () => {
    expect(isAllowedSportsPath([".."])).toBe(false);
    expect(isAllowedSportsPath(["."])).toBe(false);
    expect(isAllowedSportsPath(["spot\u0000light"])).toBe(false);
    expect(isAllowedSportsPath(["spot light"])).toBe(false);
  });

  it("builds an encoded backend URL below the sports prefix", () => {
    expect(buildSportsBackendUrl("https://backend.example/api/v1/", ["spotlight"])).toBe(
      "https://backend.example/api/v1/sports/spotlight"
    );
    expect(
      buildSportsBackendUrl("https://backend.example/api/v1", ["spotlight"], "?limit=12")
    ).toBe("https://backend.example/api/v1/sports/spotlight?limit=12");
  });
});
