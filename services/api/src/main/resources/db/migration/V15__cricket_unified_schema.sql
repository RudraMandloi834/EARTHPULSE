-- Phase 3B: unified cricket schema (Big Balls + Highlightly adapters).
-- Compact tables only; JSONB used for complex nested payloads (teams, score,
-- innings, standings, player profile/summary, highlight detail, discrepancy details).

CREATE TABLE IF NOT EXISTS cricket_matches (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    provider VARCHAR(20) NOT NULL,
    provider_id VARCHAR(255),
    status VARCHAR(20),
    format VARCHAR(10),
    series VARCHAR(255),
    venue VARCHAR(255),
    headline VARCHAR(500),
    teams JSONB,
    score JSONB,
    innings JSONB,
    scorecard_available BOOLEAN,
    primary_provider VARCHAR(20),
    scheduled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_provider_mappings (
    provider VARCHAR(20) NOT NULL,
    provider_id VARCHAR(255) NOT NULL,
    internal_id VARCHAR(64),
    match_key VARCHAR(255),
    confidence DOUBLE PRECISION,
    evidence JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_live_state (
    match_id VARCHAR(64) NOT NULL,
    innings_id VARCHAR(64) NOT NULL,
    runs INT NOT NULL,
    wickets INT NOT NULL,
    overs VARCHAR(32),
    run_rate VARCHAR(32),
    target INT,
    required_run_rate VARCHAR(32),
    match_status VARCHAR(20),
    provider VARCHAR(20),
    provider_recorded_at TIMESTAMPTZ,
    fetched_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    data_availability VARCHAR(20),
    PRIMARY KEY (match_id, innings_id)
);

CREATE TABLE IF NOT EXISTS cricket_scorecards (
    match_id VARCHAR(64) NOT NULL PRIMARY KEY,
    availability VARCHAR(20),
    innings JSONB,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_series (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    name VARCHAR(255),
    format VARCHAR(10),
    season INT,
    match_count INT NOT NULL DEFAULT 0,
    status VARCHAR(20),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_standings (
    league_id VARCHAR(64) NOT NULL,
    season INT NOT NULL,
    standings JSONB,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (league_id, season)
);

CREATE TABLE IF NOT EXISTS cricket_players (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    name VARCHAR(255),
    team VARCHAR(255),
    profile JSONB,
    summary JSONB,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_highlights (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    title VARCHAR(500),
    category VARCHAR(100),
    thumbnail_url VARCHAR(500),
    embed_url VARCHAR(500),
    source VARCHAR(100),
    channel VARCHAR(255),
    duration VARCHAR(32),
    published_at TIMESTAMPTZ,
    match_id VARCHAR(64),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_provider_health (
    provider VARCHAR(20) NOT NULL PRIMARY KEY,
    status VARCHAR(20),
    last_success_at TIMESTAMPTZ,
    last_failure_at TIMESTAMPTZ,
    last_error VARCHAR(500),
    consecutive_failures INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cricket_discrepancies (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    match_id VARCHAR(64),
    field VARCHAR(100),
    provider_a VARCHAR(20),
    provider_b VARCHAR(20),
    details JSONB,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Unique provider id mapping (partial to allow nulls)
CREATE UNIQUE INDEX IF NOT EXISTS uq_cricket_match_provider_provider_id
    ON cricket_matches (provider, provider_id)
    WHERE provider_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_cricket_provider_mapping_provider_provider_id
    ON cricket_provider_mappings (provider, provider_id);

-- Lookup indexes (necessary only)
CREATE INDEX IF NOT EXISTS idx_cricket_matches_status ON cricket_matches (status);
CREATE INDEX IF NOT EXISTS idx_cricket_live_state_match_id ON cricket_live_state (match_id);
CREATE INDEX IF NOT EXISTS idx_cricket_highlights_match_id ON cricket_highlights (match_id);
CREATE INDEX IF NOT EXISTS idx_cricket_discrepancies_match_id ON cricket_discrepancies (match_id);
