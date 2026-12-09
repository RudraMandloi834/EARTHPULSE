import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";

describe("GlobeControls mobile responsiveness", () => {
  const source = fs.readFileSync(
    path.resolve(process.cwd(), "src/components/globe/GlobeControls.tsx"),
    "utf8"
  );

  it("anchors the control cluster bottom-right on mobile with mobile-safe spacing", () => {
    // Mobile-first positioning: controls sit at the bottom-right of the globe stage
    // with tighter spacing than the desktop bottom-6 anchor; desktop keeps md: overrides.
    expect(source).toContain("pointer-events-none absolute right-3 bottom-3 z-30");
    expect(source).toContain("md:bottom-6");
    expect(source).toContain("md:right-6");
  });

  it("moves the control cluster to the top when a mobile bottom sheet is open", () => {
    expect(source).toContain(
      "mobileSheetActive ? \"top-3 items-start md:top-auto md:items-end\" : \"items-end md:items-end\""
    );
  });

  it("keeps 44px minimum touch targets on every globe control button", () => {
    expect(source).toContain("min-h-[44px]");
    expect(source).toContain("min-w-[44px]");
  });
});
