import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  clearCricketSnapshot,
  readCricketSnapshot,
  writeCricketSnapshot,
} from "./cricketSnapshot";
import type {
  CricketCompetition,
  CricketMatch,
} from "./cricketTypes";

function createMatch(id: string, status: "LIVE" | "SCHEDULED" | "COMPLETED"): CricketMatch {
  return {
    id,
    status,
    teams: [],
    headline: null,
  } as unknown as CricketMatch;
}

function createCompetition(id: string): CricketCompetition {
  return { id } as unknown as CricketCompetition;
}

class MemoryStorage {
  private readonly data = new Map<string, string>();

  getItem(key: string): string | null {
    return this.data.has(key) ? (this.data.get(key) as string) : null;
  }

  setItem(key: string, value: string): void {
    this.data.set(key, value);
  }

  removeItem(key: string): void {
    this.data.delete(key);
  }
}

describe("Cricket Centre Phase 7 — last-known-good snapshot", () => {
  let storage: MemoryStorage;

  beforeEach(() => {
    storage = new MemoryStorage();
    vi.stubGlobal("window", { sessionStorage: storage });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    clearCricketSnapshot();
  });

  it("round-trips verified collections through sessionStorage", () => {
    const collections = {
      live: [createMatch("m1", "LIVE")],
      upcoming: [createMatch("m2", "SCHEDULED")],
      results: [],
      competitions: [createCompetition("c1")],
    };

    writeCricketSnapshot(collections);

    const snapshot = readCricketSnapshot();
    expect(snapshot).not.toBeNull();
    expect(snapshot?.collections.live).toHaveLength(1);
    expect(snapshot?.collections.upcoming).toHaveLength(1);
    expect(snapshot?.collections.competitions).toHaveLength(1);
  });

  it("returns null for corrupted storage and expired snapshots", () => {
    storage.setItem("earthpulse:cricket-centre:snapshot:v1", "not-json");

    expect(readCricketSnapshot()).toBeNull();

    const now = Date.now();
    writeCricketSnapshot(
      {
        live: [createMatch("m1", "LIVE")],
        upcoming: [],
        results: [],
        competitions: [],
      },
      now - 11 * 60 * 1000
    );

    expect(readCricketSnapshot(now)).toBeNull();
  });

  it("drops live data older than the live freshness window but keeps other collections", () => {
    const now = Date.now();
    const collections = {
      live: [createMatch("m1", "LIVE")],
      upcoming: [createMatch("m2", "SCHEDULED")],
      results: [],
      competitions: [],
    };

    writeCricketSnapshot(collections, now - 5 * 60 * 1000);

    const snapshot = readCricketSnapshot(now);
    expect(snapshot).not.toBeNull();
    expect(snapshot?.collections.live).toHaveLength(0);
    expect(snapshot?.collections.upcoming).toHaveLength(1);
  });

  it("filters out matches without a real id", () => {
    const collections = {
      live: [createMatch("m1", "LIVE"), { status: "LIVE", teams: [] } as unknown as CricketMatch],
      upcoming: [],
      results: [],
      competitions: [],
    };

    writeCricketSnapshot(collections);

    const snapshot = readCricketSnapshot();
    expect(snapshot?.collections.live).toHaveLength(1);
  });
});
