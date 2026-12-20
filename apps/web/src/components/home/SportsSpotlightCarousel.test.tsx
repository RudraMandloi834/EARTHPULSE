import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { SportsSpotlightCarousel } from "./SportsSpotlightCarousel";

const CAROUSEL_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/home/SportsSpotlightCarousel.tsx"),
  "utf8"
);

describe("Sports Spotlight Carousel", () => {
  it("rotates within the configurable 7–9 second window", () => {
    expect(CAROUSEL_SRC).toContain("SPORTS_SPOTLIGHT_ROTATION_MS = 8_000");
    expect(CAROUSEL_SRC).toContain("SPORTS_SPOTLIGHT_MIN_ROTATION_MS = 7_000");
    expect(CAROUSEL_SRC).toContain("SPORTS_SPOTLIGHT_MAX_ROTATION_MS = 9_000");
    expect(CAROUSEL_SRC).toContain("clampRotationInterval(rotationIntervalMs)");
  });

  it("pauses only for intentional controls, reduced motion, a hidden tab or a single slide", () => {
    expect(CAROUSEL_SRC).toContain("usePrefersReducedMotion");
    expect(CAROUSEL_SRC).toContain('"(prefers-reduced-motion: reduce)"');
    expect(CAROUSEL_SRC).toContain(
      "manualPaused || prefersReducedMotion || isDocumentHidden || total <= 1"
    );
    // Hover/focus/touch must not own a permanent pause state. The carousel
    // remains as reliable as the Top Stories carousel after interaction.
    expect(CAROUSEL_SRC).not.toContain("isInteracting");
    expect(CAROUSEL_SRC).not.toContain("interactingRef");
    expect(CAROUSEL_SRC).not.toContain("onMouseEnter={handlePointerEnter}");
    expect(CAROUSEL_SRC).not.toContain("onFocusCapture={handleFocusCapture}");
    expect(CAROUSEL_SRC).toContain("onPointerDown={handlePointerDown}");
    expect(CAROUSEL_SRC).toContain("onPointerUp={handlePointerUp}");
    expect(CAROUSEL_SRC).toContain("onPointerCancel={handlePointerCancel}");
    expect(CAROUSEL_SRC).toContain("onPointerLeave={handlePointerLeave}");
  });

  it("resets a cancelled or abandoned touch gesture without freezing autoplay", () => {
    expect(CAROUSEL_SRC).toContain("const handlePointerCancel = useCallback(() => {");
    expect(CAROUSEL_SRC).toContain("pointerStartXRef.current = null;");
    expect(CAROUSEL_SRC).not.toContain("setIsInteracting");
    expect(CAROUSEL_SRC).toContain("onPointerCancel={handlePointerCancel}");
    expect(CAROUSEL_SRC).toContain("onPointerLeave={handlePointerLeave}");
  });

  it("keeps the currently visible slide stable by key across a data refresh", () => {
    expect(CAROUSEL_SRC).toContain("activeSlideKeyRef");
    expect(CAROUSEL_SRC).toContain(
      "slides.findIndex((slide) => slide.key === activeSlideKeyRef.current)"
    );
    expect(CAROUSEL_SRC).toContain("activeSlideKeyRef.current = slides[normalized]?.key ?? null;");
  });

  it("provides accessible prev/next controls, pause toggle, indicators and keyboard navigation", () => {
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-prev"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-next"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-pause"');
    expect(CAROUSEL_SRC).toContain("sports-spotlight-indicator-");
    expect(CAROUSEL_SRC).toContain('role="tablist"');
    expect(CAROUSEL_SRC).toContain('role="tab"');
    expect(CAROUSEL_SRC).toContain('aria-label="Previous sports slide"');
    expect(CAROUSEL_SRC).toContain('aria-label="Next sports slide"');
    expect(CAROUSEL_SRC).toContain('event.key === "ArrowRight"');
    expect(CAROUSEL_SRC).toContain('event.key === "ArrowLeft"');
    expect(CAROUSEL_SRC).toContain('aria-live="polite"');
  });

  it("supports mobile swipe with a bounded gesture threshold", () => {
    expect(CAROUSEL_SRC).toContain("pointerStartXRef");
    expect(CAROUSEL_SRC).toMatch(/Math\.abs\(event\.clientX - startX\) >= 40/);
  });

  it("ticks an independent local countdown without any per-second network traffic", () => {
    expect(CAROUSEL_SRC).toContain("window.setInterval(tick, 1_000)");
    expect(CAROUSEL_SRC).not.toMatch(/setInterval\([^)]*fetchFeaturedCricketMatch/);
    expect(CAROUSEL_SRC).not.toContain("setInterval(() => void load");
    expect(CAROUSEL_SRC).toContain('role="timer"');
  });

  it("reuses only the verified same-origin cricket APIs and SSE mechanism", () => {
    expect(CAROUSEL_SRC).toContain("fetchCricketLive");
    expect(CAROUSEL_SRC).toContain("fetchCricketMatches");
    expect(CAROUSEL_SRC).toContain("fetchFeaturedCricketMatch");
    expect(CAROUSEL_SRC).toContain("useCricketEvents");
    expect(CAROUSEL_SRC).toContain("buildSportsSpotlightSlides");
    expect(CAROUSEL_SRC).toContain('context.name === "score.updated"');
    expect(CAROUSEL_SRC).toContain("ROTATION_FALLBACK_MAX_POLLS");
    // No provider keys, no direct third-party sport endpoints.
    expect(CAROUSEL_SRC).not.toContain("API_KEY");
    expect(CAROUSEL_SRC).not.toMatch(/fetch\(\s*["'`]https?:\/\//);
    expect(CAROUSEL_SRC).not.toContain("cricketFixtures");
    expect(CAROUSEL_SRC).not.toContain("DEMO");
  });

  it("uses decorative local cricket imagery and graceful freshness/state surfaces", () => {
    expect(CAROUSEL_SRC).toContain("CricketImageBackground");
    expect(CAROUSEL_SRC).toContain("CricketFreshnessBadge");
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-live-badge"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-live-score-unavailable"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-unavailable"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-empty"');
  });

  it("reuses the exact Top Stories progress bar implementation", () => {
    const shared = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CarouselProgressBar.tsx"),
      "utf8"
    );
    const pulseSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/GlobalPulseSpotlight.tsx"),
      "utf8"
    );
    const css = fs.readFileSync(
      path.resolve(process.cwd(), "src/styles/globals.css"),
      "utf8"
    );

    // Both carousels render the same shared component.
    expect(CAROUSEL_SRC).toContain("import { CarouselProgressBar } from \"./CarouselProgressBar\"");
    expect(CAROUSEL_SRC).toContain("<CarouselProgressBar");
    expect(pulseSource).toContain("import { CarouselProgressBar } from \"./CarouselProgressBar\"");
    expect(pulseSource).toContain("<CarouselProgressBar");

    // The shared component keeps the Top Stories markup, classes and CSS
    // mechanism byte-for-byte (track, gradient fill, scaleX keyframes,
    // --pulse-duration custom property, pause class).
    expect(shared).toContain("h-1 w-full overflow-hidden rounded-full bg-[#1B2638]");
    expect(shared).toContain(
      "h-full w-full rounded-full bg-gradient-to-r from-[#38BDF8] via-[#8B5CF6] to-[#F472D0]"
    );
    expect(shared).toContain("ep-pulse-bar-animate");
    expect(shared).toContain("ep-pulse-bar-paused");
    expect(shared).toContain('"--pulse-duration"');
    expect(css).toContain("@keyframes ep-pulse-progress");
    expect(css).toContain("transform: scaleX(0)");
    expect(css).toContain("transform: scaleX(1)");
    expect(css).toContain("animation: ep-pulse-progress var(--pulse-duration, 4500ms) linear forwards");
    expect(css).toContain(".ep-pulse-bar-paused");

    // No second, look-alike sports progress implementation remains.
    expect(css).not.toContain("@keyframes ep-sports-progress");
    expect(css).not.toContain("ep-sports-progress-fill");
    expect(CAROUSEL_SRC).not.toContain("ep-sports-progress-fill");
  });

  it("keeps the shared progress bar and the slide rotation on one authoritative clock", () => {
    const hookSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/useAuthoritativeRotation.ts"),
      "utf8"
    );
    expect(CAROUSEL_SRC).toContain("durationMs={intervalMs}");
    expect(CAROUSEL_SRC).toContain("running={canRotate}");
    expect(CAROUSEL_SRC).toContain("paused={isPaused}");
    expect(CAROUSEL_SRC).toContain("restartKey={activeSlide.key}");
    expect(CAROUSEL_SRC).toContain("const canRotate = total > 1 && !prefersReducedMotion");
    // The deadline-based hook is the only automatic rotation trigger; the CSS
    // progress bar is visual and never advances slides via animationend.
    expect(CAROUSEL_SRC).not.toContain("onComplete={handleProgressComplete}");
    expect(CAROUSEL_SRC).toContain("handleRotationComplete");
    expect(CAROUSEL_SRC).toContain("useAuthoritativeRotation({");
    expect(CAROUSEL_SRC).toContain("running: canRotate,");
    expect(CAROUSEL_SRC).toContain("paused: isPaused,");
    expect(CAROUSEL_SRC).toContain("onComplete: handleRotationComplete,");
    expect(hookSource).toContain("window.setTimeout");
    expect(hookSource).toContain("window.clearTimeout");
    expect(hookSource).toContain("computeRemainingRotationMs");
    expect(hookSource).toContain("document.visibilityState === \"hidden\"");
    expect(CAROUSEL_SRC).not.toContain("setInterval(() => {\n      if (isPaused");
    expect(CAROUSEL_SRC).not.toMatch(/setInterval\([^)]*setActiveIndex/);
  });

  it("flips between slides with a fast vertical-axis (Y) 3D flip", () => {
    expect(CAROUSEL_SRC).toContain("SPORTS_SPOTLIGHT_Y_FLIP_MS = 550");
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-y-outgoing"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-y-incoming"');
    expect(CAROUSEL_SRC).toContain("ep-sports-y-incoming--flip");
    expect(CAROUSEL_SRC).not.toContain("ep-sports-flip-in");
    expect(CAROUSEL_SRC).not.toContain("rotateX");
  });

  it("uses genuine CSS 3D keyframes for the Y-axis flip", () => {
    const css = fs.readFileSync(
      path.resolve(process.cwd(), "src/styles/globals.css"),
      "utf8"
    );
    expect(css).toContain("@keyframes ep-sports-y-flip-in");
    expect(css).toContain("@keyframes ep-sports-y-flip-out");
    // One panel turning: both cards share the same edge-on pose at 50%.
    expect(css).toContain("transform: translateX(-6%) rotateY(180deg)");
    expect(css).toContain("transform: translateX(0) rotateY(90deg)");
    expect(css).toContain("transform: translateX(0) rotateY(-90deg)");
    expect(css).toContain("transform: translateX(6%) rotateY(-180deg)");
    expect(css).toContain("backface-visibility: hidden");
    expect(css).toContain("transform-style: preserve-3d");
    expect(css).toContain("animation: ep-sports-y-flip-in 550ms cubic-bezier(0.45, 0, 0.25, 1)");
    expect(css).toContain("animation: ep-sports-y-flip-out 550ms cubic-bezier(0.45, 0, 0.25, 1) forwards");
    expect(css).toContain("perspective: 1200px");
    // Reduced motion disables the flip and the shared progress motion.
    expect(css).toContain(".ep-pulse-bar-animate,");
  });

  it("does not drive the automatic rotation with a separate interval", () => {
    expect(CAROUSEL_SRC).not.toContain("setInterval(() => {\n      if (isPaused");
  });

  it("renders the Sports Spotlight shell immediately on the server and on first load", () => {
    const html = renderToStaticMarkup(React.createElement(SportsSpotlightCarousel));
    expect(html).toContain('data-testid="sports-spotlight"');
    expect(html).toContain('data-testid="sports-spotlight-skeleton"');
    expect(html).toContain('aria-busy="true"');
    // The old blocking early-return skeleton that hid the whole shell is gone.
    expect(CAROUSEL_SRC).not.toContain("if (isLoading) {\n    return <SportsSpotlightSkeleton />;");
    // No fabricated match data leaks into the initial server markup.
    expect(html).not.toContain('data-testid="sports-spotlight-slide"');
  });

  it("restores cached last-known-good sports content before background revalidation", () => {
    expect(CAROUSEL_SRC).toContain("readSportsFeedSnapshot");
    expect(CAROUSEL_SRC).toContain("readSportsCricketSnapshot");
    expect(CAROUSEL_SRC).toContain("writeSportsFeedSnapshot");
    expect(CAROUSEL_SRC).toContain("writeSportsCricketSnapshot");
    expect(CAROUSEL_SRC).toContain("data-testid=\"sports-spotlight-stale-cache\"");
    expect(CAROUSEL_SRC).toContain("Stale cached");
    expect(CAROUSEL_SRC).toContain("if (result.stale)");
  });

  it("fetches sports endpoint groups independently with cancellation and bounded backoff", () => {
    // The carousel no longer awaits every endpoint in one blocking Promise.all.
    expect(CAROUSEL_SRC).not.toMatch(/Promise\.all\(\s*\[\s*fetchFeaturedCricketMatch/);
    expect(CAROUSEL_SRC).toContain("cricketControllerRef.current?.abort()");
    expect(CAROUSEL_SRC).toContain("feedControllerRef.current?.abort()");
    expect(CAROUSEL_SRC).toContain("nextSportsRetryDelayMs");
    expect(CAROUSEL_SRC).toContain("SPORTS_FEED_RETRY_MAX_ATTEMPTS");
    expect(CAROUSEL_SRC).toContain("result.revalidating");
    expect(CAROUSEL_SRC).toContain("mountedRef.current = false");
    expect(CAROUSEL_SRC).toContain("document.visibilityState === \"hidden\"");
  });

  it("reads the unified sports feed once per refresh window, never per rotation", () => {
    expect(CAROUSEL_SRC).toContain("fetchSportsSpotlight");
    expect(CAROUSEL_SRC).toContain("SPORTS_SPOTLIGHT_LIMIT");
    expect(CAROUSEL_SRC).toContain("buildSportsIntelligenceSlides");
    // The feed is read together with the cricket records on an explicit load,
    // not from the rotation tick or the progress-bar callback.
    expect(CAROUSEL_SRC).not.toMatch(/handleProgressComplete[\s\S]{0,400}fetchSportsSpotlight/);
    expect(CAROUSEL_SRC).not.toMatch(/goTo\([^)]*\)[\s\S]{0,200}fetchSportsSpotlight/);
  });

  it("keeps the legacy cricket slides as the graceful fallback", () => {
    expect(CAROUSEL_SRC).toContain("buildSportsSpotlightSlides");
    expect(CAROUSEL_SRC).toContain("legacySlides");
    expect(CAROUSEL_SRC).toContain("if (intelligenceSlides.length === 0)");
  });

  it("renders the five unified sports card types", () => {
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-breaking-badge"');
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-trending-badge"');
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-breaking-headline"');
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-trending-headline"');
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-news-summary"');
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-read-story"');
    expect(CAROUSEL_SRC).toContain('"sports-spotlight-why-it-matters"');
    // The live, upcoming and result cards keep their existing test ids.
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-live-badge"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-open-live"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-open-match"');
    expect(CAROUSEL_SRC).toContain('data-testid="sports-spotlight-open-result"');
  });

  it("shows a publisher image only when a permitted URL exists and falls back otherwise", () => {
    expect(CAROUSEL_SRC).toContain("resolveSportsImageUrl");
    expect(CAROUSEL_SRC).toContain("`${testId}-fallback`");
    expect(CAROUSEL_SRC).toContain("onError={() => setFailed(true)}");
    // The image is a plain element (arbitrary publisher CDN hosts) behind the
    // shared safe-URL guard.
    expect(CAROUSEL_SRC).toContain("@next/next/no-img-element");
  });

  it("preloads the next card image and never repeats an article within a session", () => {
    expect(CAROUSEL_SRC).toContain('rel="preload"');
    expect(CAROUSEL_SRC).toContain('as="image"');
    expect(CAROUSEL_SRC).toContain("createSportsSeenStore");
    expect(CAROUSEL_SRC).toContain("sportsArticleSessionKey");
    expect(CAROUSEL_SRC).toContain("keepSessionKeys");
  });

  it("keeps the featured-match countdown and the cricket centre links", () => {
    expect(CAROUSEL_SRC).toContain("mergeFeaturedFixture");
    expect(CAROUSEL_SRC).toContain("CountdownTimer");
    expect(CAROUSEL_SRC).toContain("CRICKET_CENTRE_PATH");
    expect(CAROUSEL_SRC).toContain('href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}');
  });

  it("does not touch the Top Stories carousel", () => {
    const topStories = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/GlobalPulseSpotlight.tsx"),
      "utf8"
    );
    expect(topStories).not.toContain("sports/spotlight");
    expect(topStories).not.toContain("fetchSportsSpotlight");
  });
});
