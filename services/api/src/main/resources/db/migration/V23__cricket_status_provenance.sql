-- V23: provider status provenance and observation timestamps for cricket matches.
-- Additive only. Existing rows are intentionally NOT backfilled: an unobserved
-- active status must be treated as UNVERIFIED/STALE at read time instead of
-- being promoted to LIVE based solely on database presence.

ALTER TABLE cricket_matches
    ADD COLUMN IF NOT EXISTS status_provider VARCHAR(20),
    ADD COLUMN IF NOT EXISTS status_observed_at TIMESTAMPTZ;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_status_provider') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_status_provider
            CHECK (status_provider IS NULL OR status_provider IN ('BIGBALLS', 'HIGHLIGHTLY'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_cricket_matches_status_observed_at
    ON cricket_matches (status_observed_at);
