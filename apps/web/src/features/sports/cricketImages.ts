/**
 * Deterministic, licensed cricket imagery for the Cricket Centre.
 *
 * Images are Wikimedia Commons photographs served from
 * `public/assets/cricket/`. Licensing/attribution lives in
 * `docs/CRICKET_STADIUM_ASSET.md` (and `image-manifest.json`); attribution
 * URLs are never rendered in the customer UI.
 *
 * Assignment is deterministic by seed (match id / competition id) so the
 * same match always renders the same background after a refresh. Only
 * optimized WebP variants are referenced; the original JPEGs stay in the
 * asset folder for provenance and are never loaded by the browser.
 */

export const CRICKET_IMAGE_BASES = [
  "cricket-stadium-floodlights",
  "t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne",
  "eden-gardens-cricket-stadium",
  "floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020",
  "mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04",
  "lords-cricket-ground-london-ank-kumar-01",
  "mcg-grand-final-eve-2020",
  "sher-e-bangla-national-cricket-stadium-floodlights-9",
  "melbourne-cricket-ground-exterior",
  "floodlights-kennington-oval",
] as const;

export type CricketImageBase = (typeof CRICKET_IMAGE_BASES)[number];

/**
 * Wide, cinematic surfaces for hero banners and match headers. The full set is
 * still used for cards, where a 4:3 crop reads naturally. Keeping a narrower
 * list here prevents a square-ish photograph from being stretched across a
 * 21:9 editorial hero.
 */
export const CRICKET_WIDE_IMAGE_BASES = [
  "cricket-stadium-floodlights",
  "mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04",
  "sher-e-bangla-national-cricket-stadium-floodlights-9",
  "mcg-grand-final-eve-2020",
] as const;

export type CricketWideImageBase = (typeof CRICKET_WIDE_IMAGE_BASES)[number];

export interface CricketImageChoice {
  base: CricketImageBase;
  /** Small variant for cards and thumbnails. */
  src480: string;
  src960: string;
  src1920: string;
  srcSetCards: string;
  srcSetLarge: string;
}

const FALLBACK_BASE: CricketImageBase = CRICKET_IMAGE_BASES[0];

function hashSeed(seed: string): number {
  // FNV-1a style hash; unsigned 32-bit, stable across renders and reloads.
  let hash = 0x811c9dc5;
  for (let i = 0; i < seed.length; i += 1) {
    hash ^= seed.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  return hash >>> 0;
}

function buildChoice(base: CricketImageBase): CricketImageChoice {
  const src480 = `/assets/cricket/${base}-480.webp`;
  const src960 = `/assets/cricket/${base}-960.webp`;
  const src1920 = `/assets/cricket/${base}-1920.webp`;
  return {
    base,
    src480,
    src960,
    src1920,
    srcSetCards: `${src480} 480w, ${src960} 960w`,
    srcSetLarge: `${src960} 960w, ${src1920} 1920w`,
  };
}

export function pickCricketImage(seed: string | null | undefined): CricketImageChoice {
  const key = typeof seed === "string" ? seed.trim() : "";
  const base =
    key.length > 0
      ? CRICKET_IMAGE_BASES[hashSeed(key) % CRICKET_IMAGE_BASES.length] ?? FALLBACK_BASE
      : FALLBACK_BASE;
  return buildChoice(base);
}

export function pickCricketWideImage(seed: string | null | undefined): CricketImageChoice {
  const key = typeof seed === "string" ? seed.trim() : "";
  const base =
    key.length > 0
      ? CRICKET_WIDE_IMAGE_BASES[hashSeed(key) % CRICKET_WIDE_IMAGE_BASES.length] ??
        CRICKET_WIDE_IMAGE_BASES[0]
      : CRICKET_WIDE_IMAGE_BASES[0];
  return buildChoice(base);
}

export function getMatchImage(matchId: string | null | undefined): CricketImageChoice {
  return pickCricketImage(`match:${matchId ?? ""}`);
}

export function getMatchHeroImage(matchId: string | null | undefined): CricketImageChoice {
  return pickCricketWideImage(`match-hero:${matchId ?? ""}`);
}

export function getCompetitionImage(competitionId: string | null | undefined): CricketImageChoice {
  return pickCricketImage(`competition:${competitionId ?? ""}`);
}
