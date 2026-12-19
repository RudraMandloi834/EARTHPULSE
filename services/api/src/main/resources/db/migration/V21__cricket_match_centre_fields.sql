-- V21: additive match-centre and player-coverage persistence.
-- Preserves all historical tables (including cricket_highlights) and adds
-- nullable provider-supplied fields only. No values are backfilled or derived.

ALTER TABLE cricket_matches
    ADD COLUMN IF NOT EXISTS round VARCHAR(128),
    ADD COLUMN IF NOT EXISTS linescore JSONB;

ALTER TABLE cricket_live_state
    ADD COLUMN IF NOT EXISTS innings_number INTEGER,
    ADD COLUMN IF NOT EXISTS batting_team VARCHAR(255),
    ADD COLUMN IF NOT EXISTS dls_target INTEGER,
    ADD COLUMN IF NOT EXISTS result_method VARCHAR(128);
