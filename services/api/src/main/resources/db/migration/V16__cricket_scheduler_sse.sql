-- Phase 4: cricket-only scheduler, quota accounting and SSE support.
-- Additive changes only. No news-owned table, index or migration is touched.

-- Match phase is used by the adaptive refresh policy (innings break, rain
-- delay, tea/lunch/stumps, ...). Provider text remains the source of truth;
-- this column only persists the last observation between scheduler ticks.
ALTER TABLE cricket_matches
    ADD COLUMN IF NOT EXISTS match_phase VARCHAR(20);

ALTER TABLE cricket_live_state
    ADD COLUMN IF NOT EXISTS match_phase VARCHAR(20);

-- Per-provider, per-UTC-day request accounting. One row per provider/day is
-- updated in place; no row is created per polling cycle.
CREATE TABLE IF NOT EXISTS cricket_provider_usage (
    provider VARCHAR(20) NOT NULL,
    utc_day DATE NOT NULL,
    request_count INT NOT NULL DEFAULT 0,
    success_count INT NOT NULL DEFAULT 0,
    failure_count INT NOT NULL DEFAULT 0,
    rate_limited_count INT NOT NULL DEFAULT 0,
    skipped_count INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (provider, utc_day)
);

-- Short-lived distributed lease so multiple API instances do not refresh at
-- the same time. The lease is renewed by re-acquiring on each scheduler tick;
-- it is deliberately not held across provider HTTP calls by a transaction.
CREATE TABLE IF NOT EXISTS cricket_scheduler_leases (
    lock_name VARCHAR(64) NOT NULL PRIMARY KEY,
    owner_id VARCHAR(64) NOT NULL,
    locked_until TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
