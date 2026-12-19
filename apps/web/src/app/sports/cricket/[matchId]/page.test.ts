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

describe("Cricket Centre Phase 5 — match detail route", () => {
  const source = readSource("src/app/sports/cricket/[matchId]/page.tsx");

  it("renders the MatchDetail component with the route match id", () => {
    expect(source).toContain("MatchDetail");
    expect(source).toContain("matchId={params.matchId}");
  });

  it("does not resolve the match from demo fixtures", () => {
    expect(source).not.toContain("findCricketMatch");
    expect(source).not.toContain("cricketFixtures");
  });
});
