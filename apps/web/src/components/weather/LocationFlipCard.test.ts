import fs from "fs";
import path from "path";
import { describe, it, expect } from "vitest";
import { INITIAL_PANEL_STATE, panelReducer } from "@/features/layout/panelState";

describe("Premium Weather / News Flip Card Refinement", () => {
  it("preserves selected Weather | News view across refreshes and supports rapid toggles", () => {
    let state = panelReducer(INITIAL_PANEL_STATE, { type: "OPEN_LOCATION" });
    expect(state.locationTab).toBe("weather");

    // Flip Weather -> News
    state = panelReducer(state, { type: "SET_LOCATION_TAB", tab: "news" });
    expect(state.locationTab).toBe("news");

    // Rapid toggle News -> Weather -> News
    state = panelReducer(state, { type: "SET_LOCATION_TAB", tab: "weather" });
    state = panelReducer(state, { type: "SET_LOCATION_TAB", tab: "news" });
    expect(state.locationTab).toBe("news");

    // Closing primary resets panel cleanly without locking UI
    state = panelReducer(state, { type: "CLOSE_PRIMARY" });
    expect(state.activePanel).toBe("NONE");
  });

  it("defines CSS 3D flip rules, perspective depth, backface-visibility hidden, and reduced-motion crossfade", () => {
    const cssPath = path.resolve(process.cwd(), "src/styles/globals.css");
    const css = fs.readFileSync(cssPath, "utf-8");

    expect(css).toContain("perspective: 1100px");
    expect(css).toContain("transform-style: preserve-3d");
    expect(css).toContain("backface-visibility: hidden");
    expect(css).toContain("rotateY(180deg)");
    expect(css).toContain("cubic-bezier(0.22, 1, 0.36, 1)");
    expect(css).toContain("backdrop-filter: blur(20px) saturate(140%)");
    expect(css).toContain("@media (prefers-reduced-motion: reduce)");
    expect(css).toContain("transition: opacity 160ms ease");
  });

  it("renders stable header, sliding segmented switch, and independentWeather/News flip faces", () => {
    const componentPath = path.resolve(
      process.cwd(),
      "src/components/weather/EnvironmentalDetailPanel.tsx"
    );
    const source = fs.readFileSync(componentPath, "utf-8");

    expect(source).toContain('data-testid="location-segmented-switch"');
    expect(source).toContain('data-testid="location-flip-container"');
    expect(source).toContain('data-testid="location-face-weather"');
    expect(source).toContain('data-testid="location-news-first-party-panel"');
    expect(source).toContain("ep-flip-stage");
    expect(source).toContain("ep-flip-face-front");
    expect(source).toContain("ep-flip-face-back");
    expect(source).toContain("No local or regional news found for this location.");
    expect(source).toContain('data-testid="location-news-filter-bar"');
    expect(source).toContain('data-testid="location-news-scroll-list"');
    expect(source).toContain("text-[19px] md:text-[21px]");
    expect(source).toContain("text-[15px] md:text-[16px] font-semibold leading-[1.4]");
    expect(source).toContain("text-[12.5px] md:text-[13px] leading-[1.5]");
  });

  it("enforces tall viewport-responsive desktop dimensions leaving right-side globe controls unobstructed", () => {
    const sheetPath = path.resolve(process.cwd(), "src/components/ui/ResponsiveSheet.tsx");
    const sheetSource = fs.readFileSync(sheetPath, "utf-8");

    // Mobile: full-width bottom sheet with safe side margins & globe visible above
    expect(sheetSource).toContain("w-[calc(100vw-24px)]");
    expect(sheetSource).toContain("inset-x-3 bottom-[max(0.75rem,env(safe-area-inset-bottom))]");
    expect(sheetSource).toContain("h-[56dvh]");

    // Tablet & Desktop: tall intelligence drawer extending near bottom safe area while clearing GlobeControls
    expect(sheetSource).toContain("md:right-[88px]");
    expect(sheetSource).toContain("md:top-[76px]");
    expect(sheetSource).toContain("md:w-[min(42vw,410px)]");
    expect(sheetSource).toContain("lg:right-[92px]");
    expect(sheetSource).toContain("lg:top-[76px]");
    expect(sheetSource).toContain("lg:w-[min(32vw,456px)]");
    expect(sheetSource).toContain("lg:min-w-[390px]");
    expect(sheetSource).toContain("lg:max-w-[468px]");
    expect(sheetSource).toContain("lg:h-[calc(100dvh-100px)]");
  });
});
