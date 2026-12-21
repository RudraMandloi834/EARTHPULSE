# Phase 2 — Cricket Status Provenance & Provider Conflict Policy

## Problem

A persisted database row is not proof that a cricket match is currently being
played. The read path previously trusted any row whose stored `status` was
`LIVE`, `STUMPS`, `INNINGS_BREAK`, `DELAYED`, or `INTERRUPTED`. That allowed
old provider payloads (for example an `Australia vs New Zealand` fixture dated
17 Dec 2026 that remained on `STUMPS` four days later) to appear as live on
21 Dec 2026 and in Sports Spotlight `LIVE_MATCH` cards.

## Provider priority

1. **Big Balls** is the primary and authoritative provider for match status,
   phase, and live scores whenever it has observed the match.
2. **Highlightly** is a secondary provider. It may supply fixtures, metadata,
   and status only when Big Balls has not established authority for the match
   status.
3. Once a match status has been observed from Big Balls, a Highlightly payload
   can never overwrite that status, phase, raw status, or authority.
   Disagreements are recorded through `CricketConflictService` as field
   discrepancies instead of being silently overwritten or averaged.
4. Provider scores are never averaged or merged across providers.

## Persisted status provenance

`cricket_matches` stores two additive provenance columns (migration V23):

| Column | Meaning |
| --- | --- |
| `status_provider` | Provider that supplied the current stored status (`BIGBALLS` / `HIGHLIGHTLY`). |
| `status_observed_at` | Instant the status was observed from that provider. |

Observation timestamps are written on every accepted provider status update:

- Big Balls bulk live scores: `item.updatedAt()`.
- Big Balls `/state`: `state.recordedAt()`.
- Big Balls single match fetch and Highlightly payloads carry no
  observation timestamp.

The Earthpulse fetch time is never used as a provider observation time.
When a provider payload has no observation timestamp, no observation is
recorded (the stored observation is left as-is for a new row, and stays null
when there is none). A payload without an observation timestamp may not
overwrite a known newer observation either. Such statuses are `UNVERIFIED`
at read time and are downgraded to `UNKNOWN` when they are active play.

Migration V23 is additive-only. Existing rows are **not** backfilled; a legacy
active row without provenance is treated as `UNVERIFIED` rather than trusted.

## Read-time verification

Every public read verifies stored status through `CricketStatusAuthority`
using the service `Clock`:

- Active statuses (`LIVE`, `INNINGS_BREAK`, `DELAYED`, `INTERRUPTED`,
  `STUMPS`) require both a provider and an observation timestamp inside the
  15-minute freshness window (`ACTIVE_STATUS_MAX_AGE`).
- Observations more than 5 minutes in the future are rejected.
- Missing provenance => `UNVERIFIED`; observation older than the window =>
  `STALE`. Both are downgraded to public status `UNKNOWN` without inventing a
  result, and retain `statusObservedAt`, `statusProvider`, and
  `statusVerification` for diagnostics.
- Active list queries, `/cricket/live`, active status endpoints, competition
  live counts, Featured Match ranking, and Sports Spotlight exclude
  unconfirmed active rows.
- Cached list/detail snapshots are re-verified on every read, so a match that
  was confirmed live can still become stale as its observation ages out.
- Detail reads mark stale/unverified downgraded rows with `stale=true` and
  `freshness=STALE`.
- Terminal statuses and scheduled/unknown fixtures are not downgraded by the
  active-status window; terminal results still win over stale active flags.

### The 17 Dec 2026 Australia vs New Zealand case

On 21 Dec 2026 a stored `Australia vs New Zealand` row with status `STUMPS`
and a 17 Dec observation is classified `STALE`, exposed as `UNKNOWN`, excluded
from `/cricket/live` and Sports Spotlight live cards, and remains visible only
as historical/diagnostic data. If an authoritative provider genuinely confirms
the match is in progress with a recent observation, the same verification path
will allow it to be active again — date alone is never used as proof either
way.

## Refresh-time conflict & out-of-order rules

- A provider update with a strictly older observation timestamp than the
  stored status observation is rejected (out-of-order protection).
- Big Balls status/provider authority cannot be overwritten by Highlightly.
- When Highlightly disagrees with an authoritative Big Balls status, the
  disagreement is recorded as a `status` discrepancy (`BIGBALLS` expected vs
  `HIGHLIGHTLY` incoming).
- Highlightly live-state rows are not persisted for a rejected status update
  and never mix into canonical Big Balls telemetry.
- A Big Balls `/state` payload whose older timestamp agrees with the current
  status may still contribute newer score/telemetry evidence, but a stale
  payload that disagrees cannot change the status.

## Frontend contract

`CricketMatch` exposes optional `statusObservedAt`, `statusProvider`, and
`statusVerification` (`CONFIRMED` / `STALE` / `UNVERIFIED`).
`resolveMatchStatus` downgrades active statuses with `STALE` or `UNVERIFIED`
verification to `UNKNOWN` after terminal-result prose resolution, and
Sports Spotlight drops `LIVE_MATCH` feed items that are not confirmed active.

## Test coverage

Deterministic tests cover the policy:

- `CricketStatusAuthorityTest` — stale AUS/NZ fixture on 21 Dec 2026,
  missing provenance, future timestamps, freshly confirmed active match,
  non-active statuses.
- `CricketStatusProvenanceReadTest` — fixed-clock read service exclusion,
  detail downgrade/freshness, cache re-verification.
- `CricketStatusProvenanceRepositoryTest` — SQL active-query freshness.
- `CricketDataServiceTest` — out-of-order bulk rejection and Highlightly
  authority conflict recording.
- `SportsSpotlightFeedServiceTest` — stale live exclusion.
- `CricketSchemaMigrationTest` / `CricketStatusNormalizerTest` — migration V23
  and terminal/interrupted status normalization.
- Frontend tests for `resolveMatchStatus`, Sports Spotlight slides, and Sports
  Intelligence live card omission.
