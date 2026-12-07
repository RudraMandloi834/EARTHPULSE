import fs from "node:fs";
import path from "node:path";
import { describe, it, expect } from "vitest";
import tailwindConfig from "../../tailwind.config";

describe("Phase 14D-1 — Global Neon Orbit Theme System", () => {
  it("defines centralized semantic Neon Orbit CSS variables and layered gradient borders", () => {
    const cssPath = path.resolve(process.cwd(), "src/styles/globals.css");
    const css = fs.readFileSync(cssPath, "utf8");

    expect(css).toContain("--bg-main: #050711;");
    expect(css).toContain("--bg-secondary: #080D18;");
    expect(css).toContain("--bg-card: #0D1422;");
    expect(css).toContain("--bg-card-elevated: #121B2C;");
    expect(css).toContain("--border-default: #26344A;");
    expect(css).toContain("--border-muted: #1B2638;");
    expect(css).toContain("--accent-cyan: #38BDF8;");
    expect(css).toContain("--accent-blue: #3B82F6;");
    expect(css).toContain("--accent-violet: #8B5CF6;");
    expect(css).toContain("--accent-magenta: #D946EF;");
    expect(css).toContain("--accent-pink: #F472D0;");
    expect(css).toContain("--text-primary: #F4F7FF;");
    expect(css).toContain("--text-secondary: #A5B2C8;");

    // Layered inside @layer components so Tailwind fixed/absolute utilities keep higher cascade precedence
    expect(css).toContain("@layer components");
    expect(css).toContain(".ep-gradient-border");
    expect(css).toContain(".ep-gradient-border-active");
    expect(css).toContain(".ep-btn-primary");
  });

  it("exposes Neon Orbit semantic tokens cleanly in Tailwind theme config", () => {
    const colors = (tailwindConfig.theme?.extend?.colors ?? {}) as Record<string, Record<string, string>>;
    expect(colors.midnight?.DEFAULT).toBe("#050711");
    expect(colors.midnight?.secondary).toBe("#080D18");
    expect(colors.midnight?.surface).toBe("#0D1422");
    expect(colors.midnight?.elevated).toBe("#121B2C");
    expect(colors.neon?.cyan).toBe("#38BDF8");
    expect(colors.neon?.blue).toBe("#3B82F6");
    expect(colors.neon?.violet).toBe("#8B5CF6");
    expect(colors.neon?.pink).toBe("#F472D0");
  });
});
