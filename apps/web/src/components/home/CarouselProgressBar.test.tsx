import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { CarouselProgressBar } from "./CarouselProgressBar";

const SHARED_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/home/CarouselProgressBar.tsx"),
  "utf8"
);

describe("Shared CarouselProgressBar", () => {
  it("renders the exact Top Stories track and gradient fill", () => {
    const html = renderToStaticMarkup(
      React.createElement(CarouselProgressBar, {
        durationMs: 8000,
        running: true,
        paused: false,
        restartKey: "slide-1",
      })
    );

    expect(html).toContain('data-testid="pulse-progress-track"');
    expect(html).toContain('data-testid="pulse-progress-bar"');
    expect(html).toContain("h-1 w-full overflow-hidden rounded-full bg-[#1B2638]");
    expect(html).toContain(
      "h-full w-full rounded-full bg-gradient-to-r from-[#38BDF8] via-[#8B5CF6] to-[#F472D0]"
    );
    expect(html).toContain("ep-pulse-bar-animate");
    expect(html).not.toContain("ep-pulse-bar-paused");
    // The CSS animation duration is driven by the shared custom property.
    expect(html).toContain("--pulse-duration:8000ms");
  });

  it("pauses the shared fill without restarting it", () => {
    const html = renderToStaticMarkup(
      React.createElement(CarouselProgressBar, {
        durationMs: 6000,
        running: true,
        paused: true,
        restartKey: "slide-1",
      })
    );

    expect(html).toContain("ep-pulse-bar-animate");
    expect(html).toContain("ep-pulse-bar-paused");
    expect(html).toContain("--pulse-duration:6000ms");
  });

  it("never animates when the carousel cannot rotate", () => {
    const html = renderToStaticMarkup(
      React.createElement(CarouselProgressBar, {
        durationMs: 6000,
        running: false,
        paused: true,
        restartKey: "slide-1",
      })
    );

    expect(html).not.toContain("ep-pulse-bar-animate");
    expect(html).toContain("ep-pulse-bar-paused");
  });

  it("supports custom test ids so each carousel can address its own indicator", () => {
    const html = renderToStaticMarkup(
      React.createElement(CarouselProgressBar, {
        durationMs: 8000,
        running: true,
        paused: false,
        restartKey: "match:42",
        trackTestId: "sports-progress-track",
        barTestId: "sports-progress-bar",
      })
    );

    expect(html).toContain('data-testid="sports-progress-track"');
    expect(html).toContain('data-testid="sports-progress-bar"');
    expect(html).not.toContain('data-testid="pulse-progress-track"');
  });

  it("ignores animation events bubbling up from descendants", () => {
    expect(SHARED_SRC).toContain("event.target !== event.currentTarget");
    expect(SHARED_SRC).toContain("onComplete?.()");
  });
});
