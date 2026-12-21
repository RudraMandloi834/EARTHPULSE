import fs from "node:fs";
import path from "node:path";
import { afterEach, describe, expect, it, vi } from "vitest";
import { renderToStaticMarkup } from "react-dom/server";
import { PlayerProfile } from "@/components/sports/PlayerProfile";
import PlayerProfilePage from "@/app/sports/cricket/players/[playerId]/page";
import { clearCricketApiCaches, fetchCricketPlayer } from "./cricketApi";
import type { CricketBattingEntry, CricketBowlingEntry } from "./cricketTypes";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

describe("Cricket Centre Phase 7.2 — Player Profile Navigation", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    clearCricketApiCaches();
  });

  it("renders PlayerProfile loading state with Cricket Centre and Back to match breadcrumbs", () => {
    const html = renderToStaticMarkup(
      <PlayerProfile
        playerId="852dda0b-3421-5cc9-9666-11f6769e0d89"
        matchId="7a132f97-f15d-403d-9dea-21ab651a1e7c"
        displayName="Shah Abrar Hussain"
      />
    );

    expect(html).toContain('data-testid="player-profile-loading"');
    expect(html).toContain('data-testid="player-back-cricket"');
    expect(html).toContain('href="/sports/cricket"');
    expect(html).toContain('data-testid="player-back-match"');
    expect(html).toContain('href="/sports/cricket/7a132f97-f15d-403d-9dea-21ab651a1e7c"');
  });

  it("decodes route params and optional matchId/name search params on player page", () => {
    const element = PlayerProfilePage({
      params: { playerId: "852dda0b-3421-5cc9-9666-11f6769e0d89" },
      searchParams: {
        matchId: "match-123",
        name: "Shah Abrar Hussain",
      },
    });

    const html = renderToStaticMarkup(element);
    expect(html).toContain('href="/sports/cricket/match-123"');
    expect(html).toContain("Cricket Centre");
  });

  it("links batting, bowling, and squad player names in MatchDetail to /sports/cricket/players/[playerId]", () => {
    const matchDetailSource = readSource("src/components/sports/MatchDetail.tsx");

    expect(matchDetailSource).toContain("function buildPlayerHref(");
    expect(matchDetailSource).toContain("entry.playerId");
    expect(matchDetailSource).toContain("scorecard-batting-player-link");
    expect(matchDetailSource).toContain("scorecard-bowling-player-link");
    expect(matchDetailSource).toContain("squad-player-link");
    expect(matchDetailSource).toContain(`${"$"}{CRICKET_CENTRE_PATH}/players/`);
    expect(matchDetailSource).toContain('params.set("matchId"');
    expect(matchDetailSource).toContain('params.set("name"');

    // Verify optional playerId compatibility in frontend types
    const batting: CricketBattingEntry = {
      player: "Shah Abrar Hussain",
      playerId: "852dda0b-3421-5cc9-9666-11f6769e0d89",
      runs: 25,
      balls: 18,
      strikeRate: "138.89",
      fours: 3,
      sixes: 1,
      dismissal: "not out",
    };
    const bowling: CricketBowlingEntry = {
      player: "Shah Abrar Hussain",
      playerId: null,
      overs: "4.0",
      maidens: 0,
      runs: 29,
      wickets: 2,
      economy: "7.25",
      wides: 1,
      noBalls: 0,
    };
    expect(batting.playerId).toBe("852dda0b-3421-5cc9-9666-11f6769e0d89");
    expect(bowling.playerId).toBeNull();
  });

  it("labels player statistics coverage and provenance explicitly without treating missing scopes as complete", () => {
    const profileSource = readSource("src/components/sports/PlayerProfile.tsx");

    expect(profileSource).toContain('data-testid="player-coverage-provenance"');
    expect(profileSource).toContain('data-testid="player-coverage-provider"');
    expect(profileSource).toContain("getPlayerCoverageScopeLabel(player.coverage)");
    expect(profileSource).toContain("getPlayerCoverageNote(player.coverage)");
    expect(profileSource).toContain("getPlayerCoverageItems(player.coverage)");
    expect(profileSource).toContain("getProviderLabel(player.provider)");
    expect(profileSource).toContain("player.coverage?.earthpulseMatchHistoryOnly");
    expect(profileSource).toContain("Source: {getProviderLabel(player.provider)}");
    expect(profileSource).not.toContain('"Not supplied"');
  });

  it("handles AVAILABLE (null-preserving), PENDING, UNAVAILABLE, and cached PlayerProfile states honestly", async () => {
    const profileSource = readSource("src/components/sports/PlayerProfile.tsx");

    // Verify explicit PENDING / UNAVAILABLE / null-preserving branches exist in PlayerProfile
    expect(profileSource).toContain('envelope.dataStatus?.availability === "PENDING"');
    expect(profileSource).toContain('data-testid={isPending ? "player-profile-pending" : "player-profile-unavailable"}');
    expect(profileSource).toContain("Career statistics have not been supplied for this player yet. No career totals are fabricated.");
    expect(profileSource).toContain("function formatStatValue");
    expect(profileSource).toContain("if (val === null || val === undefined) return null;");
    expect(profileSource).toContain("hasBattingAggregate");
    expect(profileSource).toContain("hasBowlingAggregate");
    expect(profileSource).not.toContain("Career batting figures were not supplied");
    expect(profileSource).not.toContain("Career bowling figures were not supplied");
    expect(profileSource).toContain('data-testid="player-profile-freshness"');

    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          data: {
            id: "852dda0b-3421-5cc9-9666-11f6769e0d89",
            name: "Shah Abrar Hussain",
            team: null,
            profile: {
              role: null,
              career: { formats: ["T20"], matches: 24 },
              batting: { runs: 318, average: null, ducks: 2 },
            },
            summary: [],
          },
          dataStatus: {
            degraded: false,
            stale: false,
            unavailableProviders: [],
            fetchedAt: "2026-12-15T14:55:00Z",
            dataFreshness: "FRESH",
            availability: "AVAILABLE",
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      )
    );
    vi.stubGlobal("fetch", fetchMock);

    const first = await fetchCricketPlayer("852dda0b-3421-5cc9-9666-11f6769e0d89");
    expect(first.ok).toBe(true);
    if (first.ok) {
      expect(first.response.data?.name).toBe("Shah Abrar Hussain");
      expect(first.response.data?.team).toBeNull();
      expect(first.response.dataStatus.availability).toBe("AVAILABLE");
    }

    // Second immediate read uses bounded client cache rather than redundant network call
    const cached = await fetchCricketPlayer("852dda0b-3421-5cc9-9666-11f6769e0d89");
    expect(cached.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    // PENDING uncached player profile propagates PENDING availability honestly
    // even when backend @JsonInclude(NON_NULL) omits the null "data" property
    clearCricketApiCaches();
    fetchMock.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          dataStatus: {
            degraded: false,
            stale: false,
            unavailableProviders: [],
            fetchedAt: "2026-12-15T14:55:00Z",
            dataFreshness: "UNAVAILABLE",
            availability: "PENDING",
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      )
    );
    const pending = await fetchCricketPlayer("12345678-1234-1234-1234-1234567890ab");
    expect(pending.ok).toBe(true);
    if (pending.ok) {
      expect(pending.response.data).toBeNull();
      expect(pending.response.dataStatus.availability).toBe("PENDING");
    }

    // UNAVAILABLE envelope with omitted "data" property parses cleanly as UNAVAILABLE
    clearCricketApiCaches();
    fetchMock.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          dataStatus: {
            degraded: false,
            stale: false,
            unavailableProviders: [],
            fetchedAt: "2026-12-15T14:55:00Z",
            dataFreshness: "UNAVAILABLE",
            availability: "UNAVAILABLE",
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      )
    );
    const unavail = await fetchCricketPlayer("RG Sharma");
    expect(unavail.ok).toBe(true);
    if (unavail.ok) {
      expect(unavail.response.data).toBeNull();
      expect(unavail.response.dataStatus.availability).toBe("UNAVAILABLE");
    }
  });
});
