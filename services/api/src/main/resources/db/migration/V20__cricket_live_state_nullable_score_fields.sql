-- Phase 5.1: Live telemetry integrity.
--
-- Provider score strings can omit wickets (for example "142" instead of
-- "142/3") and detailed provider state can omit runs/wickets entirely. The
-- adapter must preserve those unknown values as NULL instead of fabricating a
-- zero-wicket or zero-run innings.
--
-- This migration is strictly necessary because V15 declared both columns
-- NOT NULL, which made it impossible to persist an unknown value without
-- coercion. The existing chk_cricket_live_state_nonneg CHECK constraint passes
-- NULL inputs in PostgreSQL, so non-negative enforcement remains intact for
-- known values.
--
-- Non-destructive: no existing rows are modified or deleted.

ALTER TABLE cricket_live_state
    ALTER COLUMN runs DROP NOT NULL;

ALTER TABLE cricket_live_state
    ALTER COLUMN wickets DROP NOT NULL;
