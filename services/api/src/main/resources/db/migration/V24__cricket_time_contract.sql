-- V24: match time/venue contract fields for cricket matches.
-- Additive only and intentionally NOT backfilled:
--   * actual_start_at is only ever written from a trusted provider-observed
--     start instant; it is never copied from scheduled_at.
--   * venue_timezone is only ever written from a validated provider-supplied
--     IANA zone id; it is never inferred from a venue name or city.
-- Existing scheduled_at values are already TIMESTAMPTZ (UTC instants).

ALTER TABLE cricket_matches
    ADD COLUMN IF NOT EXISTS actual_start_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS venue_timezone VARCHAR(64);

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_venue_timezone') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_venue_timezone
            CHECK (venue_timezone IS NULL OR btrim(venue_timezone) <> '');
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_cricket_matches_actual_start_at
    ON cricket_matches (actual_start_at);
