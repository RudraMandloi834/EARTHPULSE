-- Phase 2 Compatibility Migration (V18):
--   1. Pre-migration validation assertions (fail loudly rather than mutating/removing rows)
--   2. Status schema compatibility across cricket_matches and cricket_live_state
--      (adds STUMPS & UNKNOWN; aligns NO_RESULT as a distinct normalized terminal status)
--   3. Additive raw provider metadata columns (raw_status, raw_format) on cricket_matches
--   4. Availability column widening (VARCHAR(20) -> VARCHAR(32)) & CHECK constraints
--      supporting UNAVAILABLE_ON_PROVIDER while keeping legacy UNAVAILABLE / PROVIDER_UNAVAILABLE readable.
--
-- Non-destructive and additive only. Compatible with PostgreSQL 16 (local) and 18 (Aiven).

-- ---------------------------------------------------------------------------
-- 1. Pre-migration validation assertions
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    bad_count BIGINT;
BEGIN
    SELECT count(*) INTO bad_count
    FROM cricket_matches
    WHERE status IS NOT NULL
      AND status NOT IN (
          'LIVE', 'SCHEDULED', 'COMPLETED', 'INNINGS_BREAK', 'DELAYED',
          'INTERRUPTED', 'STUMPS', 'ABANDONED', 'CANCELLED', 'POSTPONED',
          'NO_RESULT', 'UNKNOWN'
      );
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V18 audit failed: % cricket_matches row(s) have unrecognized status values', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_live_state
    WHERE match_status IS NOT NULL
      AND match_status NOT IN (
          'LIVE', 'SCHEDULED', 'COMPLETED', 'INNINGS_BREAK', 'DELAYED',
          'INTERRUPTED', 'STUMPS', 'ABANDONED', 'CANCELLED', 'POSTPONED',
          'NO_RESULT', 'UNKNOWN'
      );
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V18 audit failed: % cricket_live_state row(s) have unrecognized match_status values', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_scorecards
    WHERE availability IS NOT NULL
      AND availability NOT IN (
          'AVAILABLE', 'NOT_STARTED', 'PENDING',
          'UNAVAILABLE_ON_PROVIDER', 'PROVIDER_UNAVAILABLE', 'FAILED', 'UNAVAILABLE'
      );
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V18 audit failed: % cricket_scorecards row(s) have unrecognized availability values', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_live_state
    WHERE data_availability IS NOT NULL
      AND data_availability NOT IN (
          'AVAILABLE', 'NOT_STARTED', 'PENDING',
          'UNAVAILABLE_ON_PROVIDER', 'PROVIDER_UNAVAILABLE', 'FAILED', 'UNAVAILABLE'
      );
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V18 audit failed: % cricket_live_state row(s) have unrecognized data_availability values', bad_count;
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 2. Raw provider metadata columns on cricket_matches (diagnostics only)
-- ---------------------------------------------------------------------------
ALTER TABLE cricket_matches
    ADD COLUMN IF NOT EXISTS raw_status VARCHAR(64);

ALTER TABLE cricket_matches
    ADD COLUMN IF NOT EXISTS raw_format VARCHAR(64);

-- ---------------------------------------------------------------------------
-- 3. Widen availability columns for UNAVAILABLE_ON_PROVIDER (23 chars -> VARCHAR(32))
-- ---------------------------------------------------------------------------
ALTER TABLE cricket_scorecards
    ALTER COLUMN availability TYPE VARCHAR(32);

ALTER TABLE cricket_live_state
    ALTER COLUMN data_availability TYPE VARCHAR(32);

-- ---------------------------------------------------------------------------
-- 4. Aligned status and availability CHECK constraints
--    Explicit NO_RESULT representation: distinct normalized terminal status
--    across DB (chk_cricket_matches_status, chk_cricket_live_state_match_status),
--    Java (CricketMatchStatus.NO_RESULT), and API/UI.
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_status') THEN
        ALTER TABLE cricket_matches
            DROP CONSTRAINT chk_cricket_matches_status;
    END IF;

    ALTER TABLE cricket_matches
        ADD CONSTRAINT chk_cricket_matches_status
        CHECK (status IS NULL OR status IN (
            'LIVE', 'SCHEDULED', 'COMPLETED', 'INNINGS_BREAK', 'DELAYED',
            'INTERRUPTED', 'STUMPS', 'ABANDONED', 'CANCELLED', 'POSTPONED',
            'NO_RESULT', 'UNKNOWN'
        ));

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_live_state_match_status') THEN
        ALTER TABLE cricket_live_state
            ADD CONSTRAINT chk_cricket_live_state_match_status
            CHECK (match_status IS NULL OR match_status IN (
                'LIVE', 'SCHEDULED', 'COMPLETED', 'INNINGS_BREAK', 'DELAYED',
                'INTERRUPTED', 'STUMPS', 'ABANDONED', 'CANCELLED', 'POSTPONED',
                'NO_RESULT', 'UNKNOWN'
            ));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_scorecards_availability') THEN
        ALTER TABLE cricket_scorecards
            ADD CONSTRAINT chk_cricket_scorecards_availability
            CHECK (availability IS NULL OR availability IN (
                'AVAILABLE', 'NOT_STARTED', 'PENDING',
                'UNAVAILABLE_ON_PROVIDER', 'PROVIDER_UNAVAILABLE', 'FAILED', 'UNAVAILABLE'
            ));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_live_state_data_availability') THEN
        ALTER TABLE cricket_live_state
            ADD CONSTRAINT chk_cricket_live_state_data_availability
            CHECK (data_availability IS NULL OR data_availability IN (
                'AVAILABLE', 'NOT_STARTED', 'PENDING',
                'UNAVAILABLE_ON_PROVIDER', 'PROVIDER_UNAVAILABLE', 'FAILED', 'UNAVAILABLE'
            ));
    END IF;
END $$;
