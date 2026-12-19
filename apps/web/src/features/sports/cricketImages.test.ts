import { describe, expect, it } from "vitest";
import {
  CRICKET_IMAGE_BASES,
  getCompetitionImage,
  getMatchImage,
  pickCricketImage,
} from "./cricketImages";

describe("Phase 6B — deterministic cricket imagery", () => {
  it("assigns the same image to the same match on every render", () => {
    const first = getMatchImage("match-1");
    const second = getMatchImage("match-1");

    expect(second.base).toBe(first.base);
    expect(first.src480).toContain("/assets/cricket/");
    expect(first.src480.endsWith("-480.webp")).toBe(true);
    expect(first.src960.endsWith("-960.webp")).toBe(true);
    expect(first.src1920.endsWith("-1920.webp")).toBe(true);
    expect(CRICKET_IMAGE_BASES).toContain(first.base);
  });

  it("varies images across different matches and competitions", () => {
    const matchBases = new Set(
      Array.from({ length: 20 }, (_, index) => getMatchImage(`match-${index}`).base)
    );
    const competitionBases = new Set(
      Array.from({ length: 20 }, (_, index) => getCompetitionImage(`comp-${index}`).base)
    );

    expect(matchBases.size).toBeGreaterThan(1);
    expect(competitionBases.size).toBeGreaterThan(1);
  });

  it("never references the megabyte originals and always has a fallback base", () => {
    for (const base of CRICKET_IMAGE_BASES) {
      const choice = pickCricketImage(base);
      expect(choice.src480).not.toContain(".jpg");
      expect(choice.srcSetCards).toContain("480w");
      expect(choice.srcSetLarge).toContain("1920w");
    }

    expect(pickCricketImage("").base).toBe(CRICKET_IMAGE_BASES[0]);
    expect(pickCricketImage(undefined).base).toBe(CRICKET_IMAGE_BASES[0]);
  });
});
