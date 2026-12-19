import { describe, it, expect } from "vitest";
import fs from "node:fs";
import path from "node:path";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

describe("Cricket Centre Phase 2 — /sports/cricket route", () => {
  const source = readSource("src/app/sports/cricket/page.tsx");

  it("renders the CricketCentre component", () => {
    expect(source).toContain("CricketCentre");
  });
});
