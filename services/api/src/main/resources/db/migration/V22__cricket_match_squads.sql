-- V22: dedicated persistence for provider-supplied cricket squads.
-- Additive only: no existing table is altered, nothing is backfilled and no
-- value is derived. Squads are stored exactly as the provider supplied them.

CREATE TABLE IF NOT EXISTS cricket_match_squads (
    match_id VARCHAR(64) NOT NULL REFERENCES cricket_matches (id) ON DELETE CASCADE,
    provider VARCHAR(20) NOT NULL,
    source VARCHAR(32) NOT NULL,
    payload JSONB NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (match_id, provider, source),
    CONSTRAINT chk_cricket_match_squad_provider
        CHECK (provider IN ('BIGBALLS', 'HIGHLIGHTLY')),
    CONSTRAINT chk_cricket_match_squad_source
        CHECK (source IN ('MATCH_SQUAD', 'TEAM_ROSTER', 'SCORECARD_PARTICIPANTS', 'NONE'))
);

CREATE INDEX IF NOT EXISTS idx_cricket_match_squads_updated_at
    ON cricket_match_squads (updated_at);
