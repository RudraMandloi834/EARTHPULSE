# Phase 4.2.2 — Big Balls Secondary-ID Ingestion Guard Report

- **Report Date (UTC):** `2026-12-16T19:51:43Z`
- **Scope:** Code + automated regression tests only for `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java`.
- **Explicit non-goals honored:** no historical reconciliation, no `INSERT`/`UPDATE`/`DELETE`/DDL, no new Flyway migrations, no provider API calls or quota consumption, no scheduler/quota changes, no production/staging access, no commit/push/deploy.

---

## 1. Executive Summary

Phase 4.2.1 identified a runtime blocker for the seven `HIGHLIGHTLY`-primary groups (`GRP-026`, `GRP-059`, `GRP-081`, `GRP-088`, `GRP-089`, `GRP-090`, `GRP-091`; 17 Big Balls secondary provider IDs). When a Big Balls provider ID that had been re-pointed to an existing Highlightly-primary canonical row was fetched again, `applyBigBallsMatch()` unconditionally executed:

```java
entity.setProvider("BIGBALLS");
entity.setProviderId(dto.id());
```

On a canonical row already owned by `HIGHLIGHTLY` this would (a) hijack the canonical provider identity and (b) attempt a second row insert owning `(BIGBALLS, dto.id())`, crashing on the unique constraint `uq_cricket_match_provider_provider_id`.

Phase 4.2.2 adds a **merge-context guard** so Big Balls ingestion linked to an existing canonical row preserves canonical provider identity/metadata, keeps the Big Balls mapping to the canonical match, and never inserts a duplicate identity — while leaving the existing Big Balls-primary alias behavior and provider refreshes intact.

**Result:** focused regression suite `CricketPhase422BigBallsSecondaryGuardTest` — `6` tests, `0` failures, `0` errors. Full backend suite: `913` tests, `0` failures, `0` errors, `6` skipped — `BUILD SUCCESS`.

---

## 2. Root Cause (from Phase 4.2.1)

`sameProviderAlias` only checked `BIGBALLS.equalsIgnoreCase(entity.getProvider())`. For a Highlightly-primary canonical (`provider = 'HIGHLIGHTLY'`) whose Big Balls duplicates remained in `cricket_matches` and were re-pointed via `cricket_provider_mappings`, the guard evaluated `false`, so the next `upsertBigBallsMatch()` overwrote provider identity and collided on `uq_cricket_match_provider_provider_id`.

---

## 3. Implemented Guard (source changes)

All changes are confined to `CricketMatchRefreshService.java`.

### 3.1 Merge-context resolution (before/after)

**Before**

```java
boolean sameProviderAlias = BIGBALLS.equalsIgnoreCase(entity.getProvider()) && ...;
```

**After** — `resolveBigBallsMergeContext(entity, incomingProviderId)` computes three independent conditions:

| Condition | Meaning |
|---|---|
| `sameProviderAlias` | Canonical row is already a Big Balls row with a *different* provider ID (existing Big Balls-primary alias behavior). |
| `highlightlyCanonical` | Canonical row `provider` **or** `primaryProvider` is `HIGHLIGHTLY`. |
| `providerIdentityOwnedElsewhere` | A different `cricket_matches` row already owns `(BIGBALLS, incomingProviderId)`. |

`preserveCanonical() = sameProviderAlias || highlightlyCanonical || providerIdentityOwnedElsewhere`.

`highlightlyCanonical` is deliberately suppressed when the row already owns the incoming Big Balls identity (`alreadySameBigBallsIdentity`), i.e. `entity.provider == BIGBALLS && entity.providerId == incomingProviderId`. Such a row is a genuine Big Balls row whose `provider` column is authoritative; a stale leftover `primaryProvider = 'HIGHLIGHTLY'` must not make it look like a Highlightly canonical and block legitimate metadata enrichment. This keeps the existing Big Balls metadata/format refresh behavior intact (verified by `CricketDataServicePhase2Test`).

When `preserveCanonical()` is true, `applyBigBallsMatch()` **skips** `setProvider("BIGBALLS")` / `setProviderId(dto.id())`, and every canonical field (teams, headline, series, venue, raw format, format, scheduled time, status/phase, score) is only updated under explicit enrichment rules rather than blind overwrite.

### 3.2 Defense-in-depth in `upsertBigBallsMatch()`

Before falling back to a fresh row insert, the service now looks up an existing owner of `(BIGBALLS, dto.id())` and, if present, redirects to that owner's canonical ID. This prevents a duplicate `cricket_matches` row even when the mapping table is missing an entry (the "orphan unmapped owner" case).

### 3.3 Completed-score preservation against stale secondary updates

`applyBigBallsMatch()` computes:

```java
CricketMatchStatus incomingParsedStatus = CricketStatusNormalizer.parseRaw(dto.status(), null, null);
...
boolean staleSecondaryScoreOnTerminal = preserveCanonical
        && existingStatus.isTerminal()
        && (incomingParsedStatus == null || !incomingParsedStatus.isTerminal());
```

**Before** the condition used `!normalized.status().isTerminal()`. Because `CricketStatusNormalizer.resolveIncoming()` *echoes* the protected terminal existing status for any incoming status, that expression was always `false` on a terminal row, so the guard never triggered: a stale `"scheduled"` Big Balls secondary payload with a `0/0` score could overwrite a completed canonical score (while keeping `COMPLETED` status). The new condition evaluates the *raw incoming* provider status, so a non-terminal (or missing) secondary status no longer clobbers a terminal canonical score. A genuinely terminal incoming update (e.g. `"finished"`) still flows through `preserveCompletedScoreMetadata()`.

---

## 4. Required Behaviors → Coverage Matrix

| # | Required behavior | Where enforced | Regression test |
|---|---|---|---|
| 1 | Big Balls secondary linked to Highlightly canonical preserves canonical `provider`/`provider_id` | `highlightlyCanonical` | test 1 |
| 2 | Big Balls primary alias to Big Balls canonical keeps existing behavior | `sameProviderAlias` | test 2 |
| 3 | Repeated ingestion of same secondary ID is idempotent | `planResolution` + `preserveCanonical` | test 3 |
| 4 | Multiple Big Balls IDs → one Highlightly canonical | `highlightlyCanonical` | test 3 |
| 5 | Existing provider-ID collision does not crash (`uq_..._provider_provider_id`) | `providerIdentityOwnedElsewhere` + `upsertBigBallsMatch` owner lookup | tests 5, 5b |
| 6 | Completed canonical receiving stale scheduled secondary preserves status/score/result | §3.3 + terminal protection | test 6 |
| 7 | Upcoming scheduled matches remain identifiable | canonical redirect on reads | test 5 |
| 8 | Cross-provider mapping uniqueness / canonical resolution | `resolveCanonicalMatchId` | tests 3, 5 |
| 9 | No duplicate `cricket_matches` rows or provider mappings | guard + owner lookup | tests 3, 5, 5b |
| 10 | No overwrite of canonical provider identity | `preserveCanonical` | tests 1, 3, 5, 6 |

---

## 5. Regression Suite

**File:** `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase422BigBallsSecondaryGuardTest.java`

`@SpringBootTest @Transactional` against local PostgreSQL (`earthpulse-postgres`, `127.0.0.1:5433`). Every test rolls back, so no rows persist. Fixtures mirror the blocked Phase 4.2.1 groups (GRP-026, GRP-081, GRP-088, GRP-089, GRP-090).

| Test | Scenario | Result |
|---|---|---|
| 1 | GRP-081 South Africa vs England Test: Big Balls secondary → Highlightly canonical preserves identity/metadata | PASS |
| 2 | Big Balls primary alias → Big Balls canonical (status LIVE applied, canonical `provider_id` retained) | PASS |
| 3 | GRP-088 Karnataka vs Assam: 3 Big Balls IDs → 1 Highlightly canonical, double ingestion, no duplicate rows/mappings | PASS |
| 5 | GRP-089/090/091 retained Big Balls duplicate rows owning `(BIGBALLS, bbId)` with re-pointed mappings: no constraint crash, canonical identity preserved, upcoming search returns only canonical | PASS |
| 5b | GRP-090 orphan unmapped Big Balls owner: no duplicate insert, mapping resolves to existing owner | PASS |
| 6 | GRP-026 completed Highlightly canonical vs stale `scheduled` then sparse `finished` Big Balls secondary: COMPLETED + rich score/result/teams preserved | PASS |

Focused command:

```
cd services/api && ./mvnw -o test -Dtest=CricketPhase422BigBallsSecondaryGuardTest -DfailIfNoTests=false
```

Result: `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`.

---

## 6. Full Backend Suite

```
cd services/api && ./mvnw -o test
```

**Result:** `Tests run: 913, Failures: 0, Errors: 0, Skipped: 6` — `BUILD SUCCESS` (total time ~44s).

The initial run of the new guard surfaced one existing-suite regression, `CricketDataServicePhase2Test.rawProviderMetadataCapturedAndPreservedAcrossBlankUpdates` (`expected T20I but was ODI`). Root cause: a genuine Big Balls row (`provider = BIGBALLS`, `providerId` equal to the incoming ID) that also carried a stale leftover `primaryProvider = HIGHLIGHTLY` was being classified as a Highlightly canonical, blocking format enrichment. Fixed by suppressing `highlightlyCanonical` for rows that already own the incoming Big Balls identity (`alreadySameBigBallsIdentity`), as described in §3.1. After the fix the full suite is green.

---

## 7. Remaining Edge Cases / Limitations

- **Stale score suppression is now strict for terminal rows.** Any incoming Big Balls secondary update whose raw status is missing/non-terminal will not modify the stored score of a terminal canonical row, even if it carries a numerically different score. This is intentional preservation behavior; a genuinely terminal incoming status is still applied via `preserveCompletedScoreMetadata()`.
- **No historical reconciliation performed.** The seven blocked Phase 4.2.1 groups remain untouched in the database. This change only makes future ingestion safe; it does not re-point existing mappings or de-duplicate retained secondary rows.
- **A row already owning the incoming Big Balls identity is always treated as a Big Balls row** (not a Highlightly canonical), even if `primaryProvider` is stale. This preserves legitimate Big Balls metadata/format refresh while still protecting true Highlightly-primary canonicals (`provider = 'HIGHLIGHTLY'`).
- **Retained duplicate physical rows remain.** Superseded Big Balls rows that still own `(BIGBALLS, providerId)` are not deleted; they are neutralized by the owner lookup and canonical redirect. Read paths resolve them to the canonical ID.
- **Provider refreshes and Big Balls ingestion remain enabled** (no suppression).

---

## 8. Non-Mutation Confirmation

Committed database snapshot taken during this phase (identical to the Phase 4.2.1 snapshot):

| Table | Rows |
|---|---:|
| `cricket_matches` | 784 |
| `cricket_provider_mappings` | 851 |
| `cricket_teams` | 250 |
| `flyway_schema_history` max rank | 19 |

- No migrations added or applied (`Schema "public": 19`).
- No provider API calls or quota consumption (all clients mocked in tests; no scheduler started).
- All test writes occur inside `@Transactional` tests and roll back.

---

## 9. Artifacts

- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java` — merge-context guard, owner lookup, stale-score guard.
- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase422BigBallsSecondaryGuardTest.java` — regression suite.
- `docs/cricket/PHASE4_2_2_BIGBALLS_SECONDARY_ID_GUARD_REPORT.md` — this report.
