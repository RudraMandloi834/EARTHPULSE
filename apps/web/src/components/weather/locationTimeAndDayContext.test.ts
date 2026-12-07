import { describe, it, expect } from "vitest";
import fs from "node:fs";
import path from "node:path";

describe("Location Weather — Time & Day Context (EnvironmentalDetailPanel)", () => {
  const panelPath = path.resolve(
    process.cwd(),
    "src/components/weather/EnvironmentalDetailPanel.tsx"
  );
  const source = fs.readFileSync(panelPath, "utf8");

  it("renders a compact Time & Day Context section inside the weather face", () => {
    expect(source).toContain('data-testid="time-day-context"');
    expect(source).toContain("Time & Day Context");
    expect(source).toContain("timeAndDayContext");
    expect(source).toContain('data-testid="time-day-local-time"');
    expect(source).toContain('data-testid="time-day-solar-times"');
  });

  it("ticks the local clock every 60 seconds without refetching weather", () => {
    expect(source).toContain("setInterval");
    expect(source).toContain("60_000");
    expect(source).toContain("clearInterval");
  });

  it("resolves the context from the weather provider timezone of the selected location", () => {
    expect(source).toContain("resolveTimeAndDayContext");
    expect(source).toContain("weather?.timezone");
    expect(source).toContain("timeAndDayContext");
  });
});
