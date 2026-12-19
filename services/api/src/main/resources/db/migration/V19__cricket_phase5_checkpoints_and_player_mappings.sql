-- Phase 5: Additive discovery checkpoints (persisting revolving window cursors,
-- next scheduled run timestamps, and dataset endpoint availability) and
-- cross-provider player identity mappings. Safe, idempotent, PG 16 & PG 18 compatible.

CREATE TABLE IF NOT EXISTS cricket_discovery_checkpoints (
    checkpoint_key VARCHAR(120) NOT NULL PRIMARY KEY,
    cursor_value INT NOT NULL DEFAULT 0,
    next_run_at TIMESTAMPTZ,
    last_run_at TIMESTAMPTZ,
    last_status VARCHAR(40),
    last_error VARCHAR(500),
    metadata JSONB,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_cricket_discovery_checkpoint_cursor_nonneg
        CHECK (cursor_value >= 0)
);

CREATE INDEX IF NOT EXISTS idx_cricket_discovery_checkpoints_next_run
    ON cricket_discovery_checkpoints (next_run_at)
    WHERE next_run_at IS NOT NULL;

CREATE TABLE IF NOT EXISTS cricket_player_provider_mappings (
    provider VARCHAR(20) NOT NULL,
    provider_player_id VARCHAR(255) NOT NULL,
    player_id VARCHAR(64) NOT NULL REFERENCES cricket_players (id) ON DELETE CASCADE,
    provider_name VARCHAR(255),
    team_id VARCHAR(64) REFERENCES cricket_teams (id) ON DELETE SET NULL,
    confidence DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (provider, provider_player_id),
    CONSTRAINT chk_cricket_player_mapping_provider
        CHECK (provider IN ('BIGBALLS', 'HIGHLIGHTLY')),
    CONSTRAINT chk_cricket_player_mapping_confidence
        CHECK (confidence >= 0.0 AND confidence <= 1.0)
);

CREATE INDEX IF NOT EXISTS idx_cricket_player_provider_mappings_player_id
    ON cricket_player_provider_mappings (player_id);

-- Backfill existing provider-scoped player rows idempotently
INSERT INTO cricket_player_provider_mappings (
    provider, provider_player_id, player_id, provider_name, team_id, confidence
)
SELECT
    p.provider,
    p.provider_player_id,
    p.id,
    p.name,
    p.team_id,
    1.0
FROM cricket_players p
WHERE p.provider IS NOT NULL
  AND btrim(p.provider) <> ''
  AND p.provider_player_id IS NOT NULL
  AND btrim(p.provider_player_id) <> ''
ON CONFLICT (provider, provider_player_id) DO NOTHING;
