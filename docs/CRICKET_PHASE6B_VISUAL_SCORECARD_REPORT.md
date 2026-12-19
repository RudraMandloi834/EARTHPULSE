# Phase 6B — Cinematic Visual Refinement + Scorecard/Status Repair

## 1. Hero simplification

`CricketCentre.tsx` hero now contains only:

- Small **Earthpulse Sports** identity.
- Heading: **"Cricket. Beyond the Score."**
- A compact live-match summary pill (phase · title · score) when a live match
  exists.
- The premium Barsapara stadium background (responsive WebP, 1920/960/480).

Removed: descriptive paragraphs, synchronisation timestamps, and the four
statistic tiles. Hero height is content-driven (no fixed height / `100vh`), so
match content sits immediately below the fold line on desktop and mobile.

## 2. Premium cricket photography

New asset set in `apps/web/public/assets/cricket/` — 10 Wikimedia Commons
photographs, each with licensed 1920/960/480 WebP derivatives (plus the
original JPEG retained for provenance). Browser never loads the originals.

| Base | License | Author |
|---|---|---|
| cricket-stadium-floodlights | CC BY-SA 4.0 | Javs1233 |
| t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne | CC BY-SA 4.0 | Abhi psy pu |
| eden-gardens-cricket-stadium | CC BY-SA 4.0 | Hemang Rindani |
| floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020 | CC BY-SA 4.0 | Mtaylor848 |
| mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04 | CC BY-SA 4.0 | DeloarAkram |
| lords-cricket-ground-london-ank-kumar-01 | CC BY-SA 4.0 | Ank Kumar |
| mcg-grand-final-eve-2020 | CC BY-SA 4.0 | Pru.mitchell |
| sher-e-bangla-national-cricket-stadium-floodlights-9 | CC BY-SA 4.0 | Nurunnaby Chowdhury (Hasive) |
| melbourne-cricket-ground-exterior | CC BY-SA 4.0 | Joanna Holman |
| floodlights-kennington-oval | CC BY-SA 3.0 | Janko Hoener |

Full attribution (source/license URLs, attribution strings) is preserved in
`docs/CRICKET_STADIUM_ASSET.md` and `apps/web/public/assets/cricket/image-manifest.json`.
No attribution or source URL is rendered in the UI.

### Deterministic assignment

`apps/web/src/features/sports/cricketImages.ts` picks an image by FNV-1a hash
of a seed (`match:<id>` / `competition:<id>`), so the same match/competition
always shows the same photograph after refresh — never random per render.
`CricketImageBackground` (`next/image`, lazy below the fold, `sizes` so phones
get small variants) renders it behind:

- Featured match,
- Every match card (subtle, dark overlay keeps scores readable),
- Competition cards (list + overview preview),
- Match Centre header (with a validated team-colour wash from the two teams'
  real colours),
- (No player-profile pages exist in this app, so no player backgrounds are
  invented.)

If an image fails to load it hides itself and the parent gradient remains.

## 3. Scorecard investigation — root causes

Traced flow: Big Balls/Highlightly → adapters (`BigBallsCricketClient`,
`HighlightlyCricketClient`) → `CricketDataService` normalization →
`cricket_matches` / `cricket_scorecards` tables → `GET /matches/{id}` +
`GET /matches/{id}/scorecard` → `fetchCricketMatch`/`fetchCricketScorecard` →
`MatchDetail` (`resolveScorecardInnings` / `isScorecardAvailable`).

**Root cause A — stale LIVE (also explains the screenshot).**
`CricketDataService.isLive(HighlightlyMatchDto)` returned `true` for *any*
non-blank `state.report`. Completed matches carry a final report
("Sri Lanka U19 won by 89 runs"), so they were classified LIVE forever;
`toHighlightlyStatus` checked `isLive` before any completed parsing, and
`CricketPhaseDetector` had no "won by" rule. `toModel` then served the stale
status to every client.

Fixes:

- `CricketPhaseDetector.isCompletedResultText(...)`: terminal prose
  (`won/lost/defeated by`, drawn/tied/abandoned/no result/postponed) →
  `COMPLETED`, checked before break/weather/live. In-play prose
  ("need 40 runs to win") does not match.
- `toMatchStatus`: terminal patterns now win over the `live` substring.
- `toHighlightlyStatus`: phase detection (incl. report text) first; a bare
  report is no longer treated as live evidence.
- `toModel`: a `LIVE` entity whose score result is a completed-result text is
  served as `COMPLETED` (also used for competition counts), so existing rows
  display correctly even before the next sync rewrites them.
- Frontend (`resolveMatchStatus` in `cricketUtils.ts`, used by
  `MatchCard`, `getLivePhaseLabel`, tab buckets and the Centre's match list):
  same completed-result rule as a defence in depth. A completed result never
  shows a LIVE badge.

**Root cause B — scorecard unavailable for the screenshot match.**
Highlightly has no scorecard endpoint (verified in Phase 3A); detailed
batting/bowling exists only via Big Balls. For a Highlightly-originated match
with no Big Balls mapping, `getScorecard` returned `UNAVAILABLE` immediately —
without checking a stored scorecard, and without falling back to the entity's
own Big Balls provider id when the mapping row was missing.

Fixes in `CricketDataService.getScorecard`:

- Stored scorecard is served (marked stale) even when no Big Balls mapping
  exists.
- If the entity itself is Big Balls-native, its `providerId` is used when the
  mapping row is absent — the scorecard is then fetched from Big Balls,
  normalized (`toInnings`), persisted to `cricket_scorecards` and mirrored
  onto the match.

**Frontend honesty fix.** When only team score + result exist (the screenshot
case), the Scorecard tab now shows a verified summary
(`match-detail-scorecard-summary`: "Team score: … · <result>") and states that
detailed batting/bowling figures are not available. No statistics are
fabricated.

## 4. Match cards

Deterministic subtle imagery, effective-status badges (no LIVE for completed
results), prominent scores/overs, result + margin only when supplied,
competition/format/venue/date unchanged. No fixed heights; grids remain
1 / md:2 / xl:3.

## 5. Performance

- Images never block match data (decorative `<img>`/`next/image`, lazy).
- Hero image remains the prioritised LCP candidate; cards use 480/960 variants.
- No new provider requests; cache/SSE/scheduler unchanged.
- Measured on `next start` (this machine): `/sports/cricket` TTFB ≈ 69 ms,
  HTML ≈ 29 KB; an image through the optimizer ≈ 26 KB in ~0.3 s cold.
- Build: `/sports/cricket` 13.6 kB route JS (133 kB with shared);
  `/sports/cricket/[matchId]` 5.38 kB (125 kB with shared).

## 6. Files changed

Backend:

- `services/api/.../scheduler/CricketPhaseDetector.java` (+ tests)
- `services/api/.../service/CricketDataService.java`
  (status normalization, `toModel` effective status, competition counts,
  scorecard stored/entity-id fallbacks)
- `services/api/.../service/CricketDataServiceTest.java` (+3 tests)

Frontend:

- `src/components/sports/CricketCentre.tsx` (hero simplification, featured +
  competition imagery)
- `src/components/sports/CricketImageBackground.tsx` (new)
- `src/components/sports/MatchCard.tsx` (imagery, effective status)
- `src/components/sports/MatchDetail.tsx` (header imagery/team colours,
  scorecard summary)
- `src/features/sports/cricketImages.ts` (new) + `cricketImages.test.ts` (new)
- `src/features/sports/cricketUtils.ts` (`resolveMatchStatus`, earlier in 6B)
- Tests: `MatchCard.test.tsx`, `MatchDetail.test.tsx`, `cricketUtils.test.ts`
- Assets: `apps/web/public/assets/cricket/*` (10 images × 3 WebP variants +
  originals + `image-manifest.json`)
- Docs: `docs/CRICKET_STADIUM_ASSET.md` (attribution), this report.

## 7. Verification (actual)

- Backend cricket suite: **153 tests, 0 failures, 0 errors, 2 skipped**
  (incl. new phase-detector and scorecard-fallback tests).
- Frontend cricket-focused Vitest: **92 passed / 8 files**.
- Full frontend suite: **601 passed / 60 files**.
- `npm run lint`: **No ESLint warnings or errors**.
- `npx tsc --noEmit`: pre-existing unrelated errors only; **0 cricket/sports
  errors**.
- `npm run build`: **Compiled successfully**.
- Production smoke (`next start` on a fresh port): hero heading present, no
  attribution URLs in served HTML, match-detail route responds.

## 8. Remaining provider limitations

- Highlightly (Basic) has no scorecard endpoint; detailed batting/bowling for
  Highlightly-only matches remains unavailable unless Big Balls covers the
  same fixture (now attempted via mapping/entity id).
- Big Balls scorecards are available for completed matches it covers;
  quarantined/unavailable responses stay honestly `UNAVAILABLE`.
- Public-display licensing sign-off for imagery/data remains external.
- No commit/push/deploy performed.
