# Phase 3 — Time, Venue & Score Contract

This document records the Phase 3 contract for cricket match timestamps,
timezones, venue-local time, scores/results and freshness thresholds.

## Timestamp storage and display

- All persisted and API timestamps (`scheduled_at`, `actual_start_at`,
  `status_observed_at`, provider timestamps) are canonical UTC instants.
  Provider timestamps with an explicit offset are normalized to `+00:00`
  without changing the instant (`CricketTimeContract`).
- Public match payloads expose explicit display metadata:
  - `displayTimezone`: platform display zone, currently `Asia/Kolkata`.
  - `displayTimezoneLabel`: `IST`.
- Frontend formatters always convert using an explicit timezone from match
  metadata (falling back to `Asia/Kolkata` / `IST`), never the browser-local
  timezone. Displayed times carry an explicit zone label (for example
  `19:00 IST`). IST date bucket keys and preset ranges remain `Asia/Kolkata`.

## Venue-local time and actual start (no fabrication)

- V24 adds nullable `actual_start_at TIMESTAMPTZ` and
  `venue_timezone VARCHAR(64)` columns with an additive, non-destructive
  migration. Existing rows are intentionally not backfilled.
- `actual_start_at` is only written from a trusted provider-observed start
  instant. It is never copied from `scheduled_at`. Scheduled and actual start
  are rendered separately when both exist.
- `venue_timezone` is only accepted when it is a valid IANA zone identifier
  supplied by a provider. It is never inferred from venue name, city or
  country. Venue-local time is rendered only when `venueTimezone` is present
  and clearly labelled (`Venue local (<IANA zone>): ...`).
- Current provider DTOs (`BigBallsMatchDto.kickoffUtc`,
  `HighlightlyMatchDto.startTime`, `HighlightlyVenueDto`) do not expose an
  actual-start timestamp or a venue timezone. Both fields therefore remain
  null in production until a trusted provider supplies them.

## Score and result validation

- `CricketScoreValidator` is applied at provider refresh boundaries, mapper
  read boundaries and persisted JSON read paths.
- Negative runs, wickets outside 0–10, malformed overs (accepted notation:
  whole overs or `x.0`–`x.5`) and control characters/overlong result text are
  dropped rather than coerced. A score with no usable field is discarded
  instead of emitted as a blank placeholder.
- Frontend formatters defensively apply the same run/wicket/overs rules and
  sanitize result text.

## Freshness thresholds

`CricketFreshnessPolicy` defines per-status maximum observation ages:

| Status | Max age |
| --- | --- |
| `LIVE` | 15 minutes |
| `INNINGS_BREAK`, `DELAYED`, `INTERRUPTED` | 30 minutes |
| `STUMPS` | 60 minutes |
| `SCHEDULED` | 6 hours |
| Terminal statuses (`COMPLETED`, `ABANDONED`, `CANCELLED`, `POSTPONED`, `NO_RESULT`) | 24 hours |
| `UNKNOWN` | 15 minutes |

Observations more than 5 minutes in the future are rejected as unverified.
Every verified match carries an internal `freshness` classification:
`FRESH`, `STALE` or `UNVERIFIED`. Active statuses without recent authoritative
provenance are downgraded to `UNKNOWN`; SQL active-list and competition-count
queries use the same per-status windows. The frontend honors both
`statusVerification` and `freshness` when resolving displayed match status.

## Schema

- `V24__cricket_time_contract.sql` is additive only: adds columns, a non-blank
  venue timezone check constraint and an index on `actual_start_at`. It does
  not delete, truncate or backfill existing match data.
