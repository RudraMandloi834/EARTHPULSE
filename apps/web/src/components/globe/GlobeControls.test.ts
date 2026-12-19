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

  it("hides mobile globe controls cleanly while any Market country, currency, or city dropdown is open and restores them when closed", () => {
    const marketSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/MarketPulseStrip.tsx"),
      "utf8"
    );
    const homeSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
      "utf8"
    );
    const containerSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/GlobeContainer.tsx"),
      "utf8"
    );
    const cesiumSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/CesiumGlobe.tsx"),
      "utf8"
    );

    // 1. MarketPulseStrip tracks country/currency, city, and details popovers via existing open states
    expect(marketSource).toContain("const isAnyPopoverOpen = countryMenuOpen || cityMenuOpen || infoOpen;");
    expect(marketSource).toContain("onPopoverOpenChange?.(isAnyPopoverOpen)");
    expect(marketSource).toContain('isAnyPopoverOpen ? "z-40" : "z-20"');
    expect(marketSource).toContain('document.addEventListener("pointerdown", handlePointerDown, true)');

    // 2. Popovers stay above cards/globe within mobile viewport bounds with opaque dark surfaces
    expect(marketSource).toContain("w-[min(15rem,calc(100vw-24px))]");
    expect(marketSource).toContain("w-[min(14rem,calc(100vw-24px))]");
    expect(marketSource).toContain("max-h-[min(17rem,calc(100dvh-160px))]");
    expect(marketSource).toContain("border border-[#26344A] bg-[#0D1422]");
    expect(marketSource).toContain("bg-[#050711] py-1.5");
    expect(marketSource).not.toContain("bg-[#080D18]/96");

    // 3. Open state flows from MarketPulseStrip -> CinematicHomepage -> GlobeContainer -> CesiumGlobe -> GlobeControls
    expect(homeSource).toContain("const [isMarketPopoverOpen, setIsMarketPopoverOpen] = useState(false);");
    expect(homeSource).toContain("hideMobileControls={isMarketPopoverOpen}");
    expect(homeSource).toContain(
      '<MarketPulseStrip layout="responsive" onPopoverOpenChange={setIsMarketPopoverOpen} />'
    );
    expect(containerSource).toContain("hideMobileControls={hideMobileControls}");
    expect(cesiumSource).toContain("hideMobileControls={hideMobileControls}");

    // 4. GlobeControls hides only on mobile (<md) while preserving desktop controls
    expect(source).toContain('hideMobileControls ? "hidden md:flex" : "flex"');
    expect(source).toContain('data-mobile-hidden={hideMobileControls ? "true" : "false"}');
  });
});
