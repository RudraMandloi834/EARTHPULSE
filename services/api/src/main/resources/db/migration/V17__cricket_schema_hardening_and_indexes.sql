-- Phase 1 (Remediation): V17 cricket schema hardening, canonical team/provider identity,
-- foreign keys, query performance indexes, and safe idempotent backfills.
-- Non-destructive and additive only. Compatible with PostgreSQL 16 (local) and 18 (Aiven).

-- ---------------------------------------------------------------------------
-- 1. Pre-constraint integrity audit (fail loudly rather than deleting/mutating)
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    bad_count BIGINT;
BEGIN
    SELECT count(*) INTO bad_count
    FROM cricket_provider_mappings
    WHERE provider IS NULL OR btrim(provider) = ''
       OR provider_id IS NULL OR btrim(provider_id) = ''
       OR internal_id IS NULL OR btrim(internal_id) = '';
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % cricket_provider_mappings row(s) have NULL/blank key columns', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM (
        SELECT provider, provider_id
        FROM cricket_provider_mappings
        GROUP BY provider, provider_id
        HAVING count(*) > 1
    ) dup;
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % duplicate (provider, provider_id) group(s) in cricket_provider_mappings', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_provider_mappings cpm
    WHERE NOT EXISTS (SELECT 1 FROM cricket_matches cm WHERE cm.id = cpm.internal_id);
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % orphan internal_id row(s) in cricket_provider_mappings', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_live_state cls
    WHERE NOT EXISTS (SELECT 1 FROM cricket_matches cm WHERE cm.id = cls.match_id);
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % orphan match_id row(s) in cricket_live_state', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_scorecards csc
    WHERE NOT EXISTS (SELECT 1 FROM cricket_matches cm WHERE cm.id = csc.match_id);
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % orphan match_id row(s) in cricket_scorecards', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_highlights ch
    WHERE ch.match_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM cricket_matches cm WHERE cm.id = ch.match_id);
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % orphan match_id row(s) in cricket_highlights', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_discrepancies cd
    WHERE cd.match_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM cricket_matches cm WHERE cm.id = cd.match_id);
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % orphan match_id row(s) in cricket_discrepancies', bad_count;
    END IF;

    SELECT count(*) INTO bad_count
    FROM cricket_matches
    WHERE provider NOT IN ('BIGBALLS', 'HIGHLIGHTLY')
       OR (status IS NOT NULL AND status NOT IN (
           'LIVE', 'SCHEDULED', 'COMPLETED', 'INNINGS_BREAK', 'DELAYED',
           'INTERRUPTED', 'ABANDONED', 'CANCELLED', 'POSTPONED', 'NO_RESULT'
       ));
    IF bad_count > 0 THEN
        RAISE EXCEPTION 'V17 audit failed: % cricket_matches row(s) have invalid provider or status', bad_count;
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 2. Primary key for cricket_provider_mappings & column widening for formats
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'cricket_provider_mappings'::regclass
          AND contype = 'p'
    ) THEN
        IF EXISTS (
            SELECT 1
            FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE c.relname = 'uq_cricket_provider_mapping_provider_provider_id'
              AND n.nspname = current_schema()
        ) THEN
            ALTER TABLE cricket_provider_mappings
                ADD CONSTRAINT pk_cricket_provider_mappings
                PRIMARY KEY USING INDEX uq_cricket_provider_mapping_provider_provider_id;
        ELSE
            ALTER TABLE cricket_provider_mappings
                ADD CONSTRAINT pk_cricket_provider_mappings
                PRIMARY KEY (provider, provider_id);
        END IF;
    END IF;
END $$;

ALTER TABLE cricket_matches
    ALTER COLUMN format TYPE VARCHAR(32);

ALTER TABLE cricket_series
    ALTER COLUMN format TYPE VARCHAR(32);

-- ---------------------------------------------------------------------------
-- 3. Canonical team, alias, provider team & series identity structures
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS cricket_teams (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    canonical_name VARCHAR(255) NOT NULL,
    normalized_key VARCHAR(255) NOT NULL,
    short_name VARCHAR(32),
    country_code VARCHAR(16),
    gender VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
    age_group VARCHAR(16) NOT NULL DEFAULT 'SENIOR',
    team_scope VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
    is_india_team BOOLEAN NOT NULL DEFAULT FALSE,
    logo_url VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_cricket_teams_gender
        CHECK (gender IN ('MENS', 'WOMENS', 'MIXED', 'UNKNOWN')),
    CONSTRAINT chk_cricket_teams_age_group
        CHECK (age_group IN ('SENIOR', 'U19', 'U23', 'A_TEAM', 'EMERGING', 'UNKNOWN')),
    CONSTRAINT chk_cricket_teams_scope
        CHECK (team_scope IN ('INTERNATIONAL', 'DOMESTIC', 'FRANCHISE', 'TOURNAMENT_SLOT', 'UNKNOWN'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_cricket_teams_normalized_key
    ON cricket_teams (normalized_key);

CREATE INDEX IF NOT EXISTS idx_cricket_teams_india_category
    ON cricket_teams (is_india_team, gender, age_group, team_scope);

CREATE TABLE IF NOT EXISTS cricket_team_aliases (
    alias_key VARCHAR(255) NOT NULL PRIMARY KEY,
    raw_alias VARCHAR(255) NOT NULL,
    team_id VARCHAR(64) NOT NULL REFERENCES cricket_teams (id) ON DELETE RESTRICT,
    alias_source VARCHAR(32) NOT NULL DEFAULT 'SEED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_cricket_team_aliases_team_id
    ON cricket_team_aliases (team_id);

CREATE TABLE IF NOT EXISTS cricket_team_provider_mappings (
    provider VARCHAR(20) NOT NULL,
    provider_team_id VARCHAR(255) NOT NULL,
    team_id VARCHAR(64) NOT NULL REFERENCES cricket_teams (id) ON DELETE RESTRICT,
    provider_team_name VARCHAR(255),
    provider_short_name VARCHAR(32),
    logo_url VARCHAR(500),
    confidence DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (provider, provider_team_id),
    CONSTRAINT chk_cricket_team_provider_confidence
        CHECK (confidence >= 0.0 AND confidence <= 1.0)
);

CREATE INDEX IF NOT EXISTS idx_cricket_team_provider_mappings_team_id
    ON cricket_team_provider_mappings (team_id);

CREATE TABLE IF NOT EXISTS cricket_series_provider_mappings (
    provider VARCHAR(20) NOT NULL,
    provider_series_id VARCHAR(255) NOT NULL,
    series_id VARCHAR(64) REFERENCES cricket_series (id) ON DELETE SET NULL,
    season INT,
    league_name VARCHAR(255),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (provider, provider_series_id)
);

CREATE INDEX IF NOT EXISTS idx_cricket_series_provider_mappings_series_id
    ON cricket_series_provider_mappings (series_id)
    WHERE series_id IS NOT NULL;

-- Additive identity columns on cricket_matches (backward-compatible)
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS home_team_id VARCHAR(64);
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS away_team_id VARCHAR(64);
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS series_id VARCHAR(64);
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS category VARCHAR(24);
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS scope VARCHAR(24);
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS is_india_match BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE cricket_matches ADD COLUMN IF NOT EXISTS india_category VARCHAR(32);

-- Additive provider scoping on cricket_players
ALTER TABLE cricket_players ADD COLUMN IF NOT EXISTS provider VARCHAR(20);
ALTER TABLE cricket_players ADD COLUMN IF NOT EXISTS provider_player_id VARCHAR(255);
ALTER TABLE cricket_players ADD COLUMN IF NOT EXISTS team_id VARCHAR(64);

CREATE UNIQUE INDEX IF NOT EXISTS uq_cricket_players_provider_player_id
    ON cricket_players (provider, provider_player_id)
    WHERE provider IS NOT NULL AND provider_player_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cricket_players_team_id
    ON cricket_players (team_id)
    WHERE team_id IS NOT NULL;

-- ---------------------------------------------------------------------------
-- 4. Foreign keys & CHECK constraints on existing cricket tables
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_provider_mappings_internal_id') THEN
        ALTER TABLE cricket_provider_mappings
            ADD CONSTRAINT fk_cricket_provider_mappings_internal_id
            FOREIGN KEY (internal_id) REFERENCES cricket_matches (id) ON DELETE CASCADE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_live_state_match_id') THEN
        ALTER TABLE cricket_live_state
            ADD CONSTRAINT fk_cricket_live_state_match_id
            FOREIGN KEY (match_id) REFERENCES cricket_matches (id) ON DELETE CASCADE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_scorecards_match_id') THEN
        ALTER TABLE cricket_scorecards
            ADD CONSTRAINT fk_cricket_scorecards_match_id
            FOREIGN KEY (match_id) REFERENCES cricket_matches (id) ON DELETE CASCADE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_highlights_match_id') THEN
        ALTER TABLE cricket_highlights
            ADD CONSTRAINT fk_cricket_highlights_match_id
            FOREIGN KEY (match_id) REFERENCES cricket_matches (id) ON DELETE SET NULL;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_discrepancies_match_id') THEN
        ALTER TABLE cricket_discrepancies
            ADD CONSTRAINT fk_cricket_discrepancies_match_id
            FOREIGN KEY (match_id) REFERENCES cricket_matches (id) ON DELETE CASCADE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_matches_home_team_id') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT fk_cricket_matches_home_team_id
            FOREIGN KEY (home_team_id) REFERENCES cricket_teams (id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_matches_away_team_id') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT fk_cricket_matches_away_team_id
            FOREIGN KEY (away_team_id) REFERENCES cricket_teams (id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_matches_series_id') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT fk_cricket_matches_series_id
            FOREIGN KEY (series_id) REFERENCES cricket_series (id) ON DELETE SET NULL;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_cricket_players_team_id') THEN
        ALTER TABLE cricket_players
            ADD CONSTRAINT fk_cricket_players_team_id
            FOREIGN KEY (team_id) REFERENCES cricket_teams (id) ON DELETE SET NULL;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_provider') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_provider
            CHECK (provider IN ('BIGBALLS', 'HIGHLIGHTLY'));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_status') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_status
            CHECK (status IS NULL OR status IN (
                'LIVE', 'SCHEDULED', 'COMPLETED', 'INNINGS_BREAK', 'DELAYED',
                'INTERRUPTED', 'ABANDONED', 'CANCELLED', 'POSTPONED', 'NO_RESULT'
            ));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_category') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_category
            CHECK (category IS NULL OR category IN ('MENS', 'WOMENS', 'YOUTH', 'MIXED', 'UNKNOWN'));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_scope') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_scope
            CHECK (scope IS NULL OR scope IN ('INTERNATIONAL', 'DOMESTIC', 'FRANCHISE', 'TOURNAMENT_SLOT', 'UNKNOWN'));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_matches_india_category') THEN
        ALTER TABLE cricket_matches
            ADD CONSTRAINT chk_cricket_matches_india_category
            CHECK (india_category IS NULL OR india_category IN (
                'MENS_INTERNATIONAL', 'WOMENS_INTERNATIONAL', 'YOUTH_U19',
                'INDIA_A', 'DOMESTIC_INDIA', 'FRANCHISE_INDIA'
            ));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_provider_mappings_confidence') THEN
        ALTER TABLE cricket_provider_mappings
            ADD CONSTRAINT chk_cricket_provider_mappings_confidence
            CHECK (confidence IS NULL OR (confidence >= 0.0 AND confidence <= 1.0));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'chk_cricket_live_state_nonneg') THEN
        ALTER TABLE cricket_live_state
            ADD CONSTRAINT chk_cricket_live_state_nonneg
            CHECK (runs >= 0 AND wickets >= 0);
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 5. Performance indexes for matches, mappings, series & highlights
-- ---------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_cricket_matches_status_scheduled_at
    ON cricket_matches (status, scheduled_at ASC);

CREATE INDEX IF NOT EXISTS idx_cricket_matches_scheduled_at
    ON cricket_matches (scheduled_at ASC);

CREATE INDEX IF NOT EXISTS idx_cricket_matches_format_scheduled_at
    ON cricket_matches (format, scheduled_at ASC);

CREATE INDEX IF NOT EXISTS idx_cricket_matches_india_status_scheduled
    ON cricket_matches (is_india_match, status, scheduled_at ASC);

CREATE INDEX IF NOT EXISTS idx_cricket_matches_home_team_scheduled
    ON cricket_matches (home_team_id, scheduled_at DESC)
    WHERE home_team_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cricket_matches_away_team_scheduled
    ON cricket_matches (away_team_id, scheduled_at DESC)
    WHERE away_team_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cricket_matches_series_scheduled
    ON cricket_matches (series, scheduled_at ASC)
    WHERE series IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cricket_matches_series_id
    ON cricket_matches (series_id)
    WHERE series_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cricket_provider_mappings_internal_id
    ON cricket_provider_mappings (internal_id);

CREATE INDEX IF NOT EXISTS idx_cricket_provider_mappings_match_key
    ON cricket_provider_mappings (match_key)
    WHERE match_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cricket_highlights_updated_at
    ON cricket_highlights (updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_cricket_series_status_name
    ON cricket_series (status, name);

-- ---------------------------------------------------------------------------
-- 6. Seed canonical teams (India men's/women's/U19/India A/domestic + global)
--    Strictly separated by (normalized_root, gender, age_group, team_scope).
-- ---------------------------------------------------------------------------
INSERT INTO cricket_teams (
    id, canonical_name, normalized_key, short_name, country_code,
    gender, age_group, team_scope, is_india_team
) VALUES
    -- India national hierarchy (never merged across gender/age/tier)
    ('team-in-india-mens-senior',   'India',                 'india|MENS|SENIOR|INTERNATIONAL',   'IND',      'IN', 'MENS',   'SENIOR', 'INTERNATIONAL', TRUE),
    ('team-in-india-womens-senior', 'India Women',           'india|WOMENS|SENIOR|INTERNATIONAL', 'IND-W',    'IN', 'WOMENS', 'SENIOR', 'INTERNATIONAL', TRUE),
    ('team-in-india-mens-u19',      'India Under-19s',       'india|MENS|U19|INTERNATIONAL',      'IND-U19',  'IN', 'MENS',   'U19',    'INTERNATIONAL', TRUE),
    ('team-in-india-womens-u19',    'India Women Under-19s', 'india|WOMENS|U19|INTERNATIONAL',    'INDW-U19', 'IN', 'WOMENS', 'U19',    'INTERNATIONAL', TRUE),
    ('team-in-india-mens-a',        'India A',               'india|MENS|A_TEAM|INTERNATIONAL',   'IND-A',    'IN', 'MENS',   'A_TEAM', 'INTERNATIONAL', TRUE),
    ('team-in-india-womens-a',      'India A Women',         'india|WOMENS|A_TEAM|INTERNATIONAL', 'INDW-A',   'IN', 'WOMENS', 'A_TEAM', 'INTERNATIONAL', TRUE),

    -- Major international teams (men's, women's, A, U19)
    ('team-au-australia-mens-senior',     'Australia',               'australia|MENS|SENIOR|INTERNATIONAL',     'AUS',    'AU', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-au-australia-womens-senior',   'Australia Women',         'australia|WOMENS|SENIOR|INTERNATIONAL',   'AUS-W',  'AU', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-gb-england-mens-senior',       'England',                 'england|MENS|SENIOR|INTERNATIONAL',       'ENG',    'GB', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-gb-england-womens-senior',     'England Women',           'england|WOMENS|SENIOR|INTERNATIONAL',     'ENG-W',  'GB', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-gb-england-womens-a',          'England A Women',         'england|WOMENS|A_TEAM|INTERNATIONAL',     'ENGW-A', 'GB', 'WOMENS', 'A_TEAM', 'INTERNATIONAL', FALSE),
    ('team-gb-england-mens-u19',          'England Under-19s',       'england|MENS|U19|INTERNATIONAL',          'ENG19',  'GB', 'MENS',   'U19',    'INTERNATIONAL', FALSE),
    ('team-nz-new-zealand-mens-senior',   'New Zealand',             'new zealand|MENS|SENIOR|INTERNATIONAL',   'NZ',     'NZ', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-nz-new-zealand-womens-senior', 'New Zealand Women',       'new zealand|WOMENS|SENIOR|INTERNATIONAL', 'NZ-W',   'NZ', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-za-south-africa-mens-senior',  'South Africa',            'south africa|MENS|SENIOR|INTERNATIONAL',  'RSA',    'ZA', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-za-south-africa-womens-senior','South Africa Women',      'south africa|WOMENS|SENIOR|INTERNATIONAL','RSA-W',  'ZA', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-pk-pakistan-mens-senior',      'Pakistan',                'pakistan|MENS|SENIOR|INTERNATIONAL',      'PAK',    'PK', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-pk-pakistan-womens-senior',    'Pakistan Women',          'pakistan|WOMENS|SENIOR|INTERNATIONAL',    'PAK-W',  'PK', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-pk-pakistan-mens-u19',         'Pakistan Under-19s',      'pakistan|MENS|U19|INTERNATIONAL',         'PAK19',  'PK', 'MENS',   'U19',    'INTERNATIONAL', FALSE),
    ('team-lk-sri-lanka-mens-senior',     'Sri Lanka',               'sri lanka|MENS|SENIOR|INTERNATIONAL',     'SL',     'LK', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-lk-sri-lanka-womens-senior',   'Sri Lanka Women',         'sri lanka|WOMENS|SENIOR|INTERNATIONAL',   'SL-W',   'LK', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-lk-sri-lanka-womens-u19',      'Sri Lanka Women Under-19s','sri lanka|WOMENS|U19|INTERNATIONAL',     'SLW19',  'LK', 'WOMENS', 'U19',    'INTERNATIONAL', FALSE),
    ('team-bd-bangladesh-mens-senior',    'Bangladesh',              'bangladesh|MENS|SENIOR|INTERNATIONAL',    'BAN',    'BD', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-bd-bangladesh-womens-senior',  'Bangladesh Women',        'bangladesh|WOMENS|SENIOR|INTERNATIONAL',  'BAN-W',  'BD', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-bd-bangladesh-womens-u19',     'Bangladesh Women Under-19s','bangladesh|WOMENS|U19|INTERNATIONAL',   'BANW19', 'BD', 'WOMENS', 'U19',    'INTERNATIONAL', FALSE),
    ('team-af-afghanistan-mens-senior',   'Afghanistan',             'afghanistan|MENS|SENIOR|INTERNATIONAL',   'AFG',    'AF', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-zw-zimbabwe-mens-senior',      'Zimbabwe',                'zimbabwe|MENS|SENIOR|INTERNATIONAL',      'ZIM',    'ZW', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-wi-west-indies-mens-senior',   'West Indies',             'west indies|MENS|SENIOR|INTERNATIONAL',   'WI',     'WI', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-wi-west-indies-womens-senior', 'West Indies Women',       'west indies|WOMENS|SENIOR|INTERNATIONAL', 'WI-W',   'WI', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-ie-ireland-mens-senior',       'Ireland',                 'ireland|MENS|SENIOR|INTERNATIONAL',       'IRE',    'IE', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-ie-ireland-womens-senior',     'Ireland Women',           'ireland|WOMENS|SENIOR|INTERNATIONAL',     'IRE-W',  'IE', 'WOMENS', 'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-np-nepal-mens-senior',         'Nepal',                   'nepal|MENS|SENIOR|INTERNATIONAL',         'NEP',    'NP', 'MENS',   'SENIOR', 'INTERNATIONAL', FALSE),
    ('team-np-nepal-womens-u19',          'Nepal Under-19s Women',   'nepal|WOMENS|U19|INTERNATIONAL',          'NEPW19', 'NP', 'WOMENS', 'U19',    'INTERNATIONAL', FALSE),
    ('team-ae-uae-womens-u19',            'United Arab Emirates Women Under-19s','united arab emirates|WOMENS|U19|INTERNATIONAL','UAEW19','AE','WOMENS','U19','INTERNATIONAL',FALSE),

    -- Indian domestic teams (Ranji / Vijay Hazare / Syed Mushtaq Ali / Duleep / Irani)
    ('team-in-dom-andhra',          'Andhra',           'andhra|MENS|SENIOR|DOMESTIC',           'ANDH', 'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-arunachal',       'Arunachal Pradesh','arunachal pradesh|MENS|SENIOR|DOMESTIC','ARUN', 'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-assam',           'Assam',            'assam|MENS|SENIOR|DOMESTIC',            'ASSM', 'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-baroda',          'Baroda',           'baroda|MENS|SENIOR|DOMESTIC',           'BDA',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-bengal',          'Bengal',           'bengal|MENS|SENIOR|DOMESTIC',           'BEN',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-bihar',           'Bihar',            'bihar|MENS|SENIOR|DOMESTIC',            'BIH',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-chandigarh',      'Chandigarh',       'chandigarh|MENS|SENIOR|DOMESTIC',       'CDG',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-chhattisgarh',    'Chhattisgarh',     'chhattisgarh|MENS|SENIOR|DOMESTIC',     'CHH',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-delhi',           'Delhi',            'delhi|MENS|SENIOR|DOMESTIC',            'DEL',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-goa',             'Goa',              'goa|MENS|SENIOR|DOMESTIC',              'GOA',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-gujarat',         'Gujarat',          'gujarat|MENS|SENIOR|DOMESTIC',          'GUJ',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-haryana',         'Haryana',          'haryana|MENS|SENIOR|DOMESTIC',          'HAR',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-himachal',        'Himachal Pradesh', 'himachal pradesh|MENS|SENIOR|DOMESTIC', 'HP',   'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-hyderabad',       'Hyderabad (India)','hyderabad india|MENS|SENIOR|DOMESTIC',  'HYD',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-jk',              'Jammu & Kashmir',  'jammu kashmir|MENS|SENIOR|DOMESTIC',    'JK',   'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-jharkhand',       'Jharkhand',        'jharkhand|MENS|SENIOR|DOMESTIC',        'JHK',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-karnataka',       'Karnataka',        'karnataka|MENS|SENIOR|DOMESTIC',        'KAR',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-kerala',          'Kerala',           'kerala|MENS|SENIOR|DOMESTIC',           'KER',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-mp',              'Madhya Pradesh',   'madhya pradesh|MENS|SENIOR|DOMESTIC',   'MP',   'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-maharashtra',     'Maharashtra',      'maharashtra|MENS|SENIOR|DOMESTIC',      'MAH',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-manipur',         'Manipur',          'manipur|MENS|SENIOR|DOMESTIC',          'MNP',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-meghalaya',       'Meghalaya',        'meghalaya|MENS|SENIOR|DOMESTIC',        'MEG',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-mizoram',         'Mizoram',          'mizoram|MENS|SENIOR|DOMESTIC',          'MIZ',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-mumbai',          'Mumbai',           'mumbai|MENS|SENIOR|DOMESTIC',           'MUM',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-nagaland',        'Nagaland',         'nagaland|MENS|SENIOR|DOMESTIC',         'NAG',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-odisha',          'Odisha',           'odisha|MENS|SENIOR|DOMESTIC',           'ODI',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-puducherry',      'Puducherry',       'puducherry|MENS|SENIOR|DOMESTIC',       'PDC',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-punjab',          'Punjab',           'punjab|MENS|SENIOR|DOMESTIC',           'PUN',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-railways',        'Railways',         'railways|MENS|SENIOR|DOMESTIC',         'RLY',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-rajasthan',       'Rajasthan',        'rajasthan|MENS|SENIOR|DOMESTIC',        'RAJ',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-rest-of-india',   'Rest of India',    'rest of india|MENS|SENIOR|DOMESTIC',    'ROI',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-saurashtra',      'Saurashtra',       'saurashtra|MENS|SENIOR|DOMESTIC',       'SAU',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-services',        'Services',         'services|MENS|SENIOR|DOMESTIC',         'SER',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-sikkim',          'Sikkim',           'sikkim|MENS|SENIOR|DOMESTIC',           'SIK',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-tamil-nadu',      'Tamil Nadu',       'tamil nadu|MENS|SENIOR|DOMESTIC',       'TN',   'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-tripura',         'Tripura',          'tripura|MENS|SENIOR|DOMESTIC',          'TRP',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-uttarakhand',     'Uttarakhand',      'uttarakhand|MENS|SENIOR|DOMESTIC',      'UTK',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-up',              'Uttar Pradesh',    'uttar pradesh|MENS|SENIOR|DOMESTIC',    'UP',   'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),
    ('team-in-dom-vidarbha',        'Vidarbha',         'vidarbha|MENS|SENIOR|DOMESTIC',         'VID',  'IN', 'MENS', 'SENIOR', 'DOMESTIC', TRUE),

    -- Indian IPL / WPL / ISPL franchises
    ('team-in-fran-csk',            'Chennai Super Kings',       'chennai super kings|MENS|SENIOR|FRANCHISE',        'CSK',  'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-mi',             'Mumbai Indians',            'mumbai indians|MENS|SENIOR|FRANCHISE',             'MI',   'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-rcb',            'Royal Challengers Bengaluru','royal challengers bengaluru|MENS|SENIOR|FRANCHISE','RCB', 'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-kkr',            'Kolkata Knight Riders',     'kolkata knight riders|MENS|SENIOR|FRANCHISE',      'KKR',  'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-srh',            'Sunrisers Hyderabad',       'sunrisers hyderabad|MENS|SENIOR|FRANCHISE',        'SRH',  'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-rr',             'Rajasthan Royals',          'rajasthan royals|MENS|SENIOR|FRANCHISE',           'RR',   'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-dc',             'Delhi Capitals',            'delhi capitals|MENS|SENIOR|FRANCHISE',             'DC',   'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-pbks',           'Punjab Kings',              'punjab kings|MENS|SENIOR|FRANCHISE',               'PBKS', 'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-lsg',            'Lucknow Super Giants',      'lucknow super giants|MENS|SENIOR|FRANCHISE',       'LSG',  'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-gt',             'Gujarat Titans',            'gujarat titans|MENS|SENIOR|FRANCHISE',             'GT',   'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-mi-w',           'Mumbai Indians Women',      'mumbai indians|WOMENS|SENIOR|FRANCHISE',           'MI-W', 'IN', 'WOMENS', 'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-rcb-w',          'Royal Challengers Bengaluru Women','royal challengers bengaluru|WOMENS|SENIOR|FRANCHISE','RCB-W','IN','WOMENS','SENIOR','FRANCHISE',TRUE),
    ('team-in-fran-dc-w',           'Delhi Capitals Women',      'delhi capitals|WOMENS|SENIOR|FRANCHISE',           'DC-W', 'IN', 'WOMENS', 'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-gg-w',           'Gujarat Giants',            'gujarat giants|WOMENS|SENIOR|FRANCHISE',           'GG',   'IN', 'WOMENS', 'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-upw-w',          'UP Warriorz',               'up warriorz|WOMENS|SENIOR|FRANCHISE',              'UPW',  'IN', 'WOMENS', 'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-majhi-mumbai',   'Majhi Mumbai',              'majhi mumbai|MENS|SENIOR|FRANCHISE',               'MM',   'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE),
    ('team-in-fran-delhi-superheros','Delhi Superheros',         'delhi superheros|MENS|SENIOR|FRANCHISE',           'DSH',  'IN', 'MENS',   'SENIOR', 'FRANCHISE', TRUE)
ON CONFLICT DO NOTHING;

-- Exact aliases for all seeded teams + known safe naming variants
INSERT INTO cricket_team_aliases (alias_key, raw_alias, team_id, alias_source)
SELECT
    btrim(regexp_replace(lower(regexp_replace(canonical_name, '[^a-zA-Z0-9]+', ' ', 'g')), '\s+', ' ', 'g')),
    canonical_name,
    id,
    'SEED'
FROM cricket_teams
ON CONFLICT DO NOTHING;

INSERT INTO cricket_team_aliases (alias_key, raw_alias, team_id, alias_source) VALUES
    ('team india',                    'Team India',                    'team-in-india-mens-senior',   'SEED'),
    ('india men',                     'India Men',                     'team-in-india-mens-senior',   'SEED'),
    ('india women s',                 'India Women''s',                'team-in-india-womens-senior', 'SEED'),
    ('india w',                       'India W',                       'team-in-india-womens-senior', 'SEED'),
    ('ind w',                         'IND-W',                         'team-in-india-womens-senior', 'SEED'),
    ('india under 19',                'India Under-19',                'team-in-india-mens-u19',      'SEED'),
    ('india u19',                     'India U19',                     'team-in-india-mens-u19',      'SEED'),
    ('india u 19',                    'India U-19',                    'team-in-india-mens-u19',      'SEED'),
    ('india women u19',               'India Women U19',               'team-in-india-womens-u19',    'SEED'),
    ('india under 19s women',         'India Under-19s Women',         'team-in-india-womens-u19',    'SEED'),
    ('india u19 women',               'India U19 Women',               'team-in-india-womens-u19',    'SEED'),
    ('india women a',                 'India Women A',                 'team-in-india-womens-a',      'SEED'),
    ('ind a women',                   'IND-A Women',                   'team-in-india-womens-a',      'SEED'),
    ('ind w a',                       'IND-W A',                       'team-in-india-womens-a',      'SEED'),
    ('england under 19',              'England Under-19',              'team-gb-england-mens-u19',    'SEED'),
    ('england u19',                   'England U19',                   'team-gb-england-mens-u19',    'SEED'),
    ('england women a',               'England Women A',               'team-gb-england-womens-a',    'SEED'),
    ('pakistan under 19',             'Pakistan Under-19',             'team-pk-pakistan-mens-u19',   'SEED'),
    ('pakistan u19',                  'Pakistan U19',                  'team-pk-pakistan-mens-u19',   'SEED'),
    ('bangladesh u19 women',          'Bangladesh U19 Women',          'team-bd-bangladesh-womens-u19','SEED'),
    ('sri lanka u19 women',           'Sri Lanka U19 Women',           'team-lk-sri-lanka-womens-u19','SEED'),
    ('nepal women under 19s',         'Nepal Women Under-19s',         'team-np-nepal-womens-u19',    'SEED'),
    ('uae women under 19s',           'UAE Women Under-19s',           'team-ae-uae-womens-u19',      'SEED'),
    ('hyderabad',                     'Hyderabad',                     'team-in-dom-hyderabad',       'SEED'),
    ('royal challengers bangalore',   'Royal Challengers Bangalore',   'team-in-fran-rcb',            'SEED'),
    ('royal challengers bangalore women','Royal Challengers Bangalore Women','team-in-fran-rcb-w',   'SEED'),
    ('gujarat giants women',          'Gujarat Giants Women',          'team-in-fran-gg-w',           'SEED'),
    ('up warriorz women',             'UP Warriorz Women',             'team-in-fran-upw-w',          'SEED')
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------------------
-- 7. Safe, repeatable backfill of teams observed in cricket_matches.teams
-- ---------------------------------------------------------------------------
WITH observed AS (
    SELECT DISTINCT ON (btrim(regexp_replace(lower(regexp_replace(btrim(t->>'name'), '[^a-zA-Z0-9]+', ' ', 'g')), '\s+', ' ', 'g')))
        btrim(t->>'name') AS raw_name,
        NULLIF(btrim(t->>'shortName'), '') AS short_name,
        btrim(regexp_replace(lower(regexp_replace(btrim(t->>'name'), '[^a-zA-Z0-9]+', ' ', 'g')), '\s+', ' ', 'g')) AS norm_name
    FROM cricket_matches,
         LATERAL jsonb_array_elements(COALESCE(teams, '[]'::jsonb)) AS t
    WHERE COALESCE(btrim(t->>'name'), '') <> ''
    ORDER BY
        btrim(regexp_replace(lower(regexp_replace(btrim(t->>'name'), '[^a-zA-Z0-9]+', ' ', 'g')), '\s+', ' ', 'g')),
        NULLIF(btrim(t->>'shortName'), '') NULLS LAST
),
unmapped AS (
    SELECT
        raw_name,
        short_name,
        norm_name,
        CASE
            WHEN norm_name ~ '(^| )(women|woman|wmns)( |$)' THEN 'WOMENS'
            ELSE 'UNKNOWN'
        END AS gender,
        CASE
            WHEN norm_name ~ '(^| )(under 19s?|u ?19)( |$)' THEN 'U19'
            WHEN norm_name ~ '(^| )(under 23s?|u ?23)( |$)' THEN 'U23'
            WHEN norm_name ~ '(^| )emerging( |$)' THEN 'EMERGING'
            WHEN norm_name ~ '(^| )a( women)?$' AND norm_name !~ '^(a1|qualifier a)' THEN 'A_TEAM'
            WHEN norm_name ~ '(^(a|b)[0-9]+( |$)|^tbc( |$)|qualifier)' THEN 'UNKNOWN'
            ELSE 'SENIOR'
        END AS age_group,
        CASE
            WHEN norm_name ~ '(^(a|b)[0-9]+( |$)|^tbc( |$)|qualifier)' THEN 'TOURNAMENT_SLOT'
            ELSE 'UNKNOWN'
        END AS team_scope,
        (norm_name ~ '(^| )india( |$)') AS is_india_team
    FROM observed o
    WHERE NOT EXISTS (
        SELECT 1 FROM cricket_team_aliases cta WHERE cta.alias_key = o.norm_name
    )
),
base_prepared AS (
    SELECT
        raw_name,
        short_name,
        norm_name,
        gender,
        age_group,
        team_scope,
        is_india_team,
        (CASE WHEN is_india_team THEN 'IN' ELSE NULL END) AS country_code,
        regexp_replace(
            CASE
                WHEN age_group = 'A_TEAM' THEN regexp_replace(
                    regexp_replace(
                        regexp_replace(norm_name, '(^| )(women|woman|wmns)( |$)', ' ', 'g'),
                        '(^| )(under 19s?|u ?19|under 23s?|u ?23|emerging)( |$)', ' ', 'g'
                    ),
                    '(^| )a( |$)', ' ', 'g'
                )
                ELSE regexp_replace(
                    regexp_replace(norm_name, '(^| )(women|woman|wmns)( |$)', ' ', 'g'),
                    '(^| )(under 19s?|u ?19|under 23s?|u ?23|emerging)( |$)', ' ', 'g'
                )
            END,
            '\s+', ' ', 'g'
        ) AS base_root
    FROM unmapped
),
prepared AS (
    SELECT
        raw_name,
        short_name,
        norm_name,
        gender,
        age_group,
        team_scope,
        is_india_team,
        country_code,
        COALESCE(NULLIF(btrim(base_root), ''), norm_name) || '|' || gender || '|' || age_group || '|' || team_scope AS normalized_key
    FROM base_prepared
),
inserted_teams AS (
    INSERT INTO cricket_teams (
        id, canonical_name, normalized_key, short_name, country_code,
        gender, age_group, team_scope, is_india_team
    )
    SELECT DISTINCT ON (normalized_key)
        'team-' || substr(md5(normalized_key), 1, 16),
        raw_name,
        normalized_key,
        short_name,
        country_code,
        gender,
        age_group,
        team_scope,
        is_india_team
    FROM prepared
    ORDER BY normalized_key, raw_name
    ON CONFLICT (normalized_key) DO NOTHING
    RETURNING id, normalized_key
)
INSERT INTO cricket_team_aliases (alias_key, raw_alias, team_id, alias_source)
SELECT
    p.norm_name,
    p.raw_name,
    COALESCE(it.id, existing.id),
    'BACKFILL'
FROM prepared p
LEFT JOIN inserted_teams it ON it.normalized_key = p.normalized_key
LEFT JOIN cricket_teams existing ON existing.normalized_key = p.normalized_key
WHERE COALESCE(it.id, existing.id) IS NOT NULL
ON CONFLICT (alias_key) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 8. Safe, repeatable backfill of canonical team FKs & category metadata on cricket_matches
-- ---------------------------------------------------------------------------
WITH match_teams AS (
    SELECT
        m.id AS match_id,
        m.series,
        ht.id AS resolved_home_id,
        ht.gender AS home_gender,
        ht.age_group AS home_age,
        ht.team_scope AS home_scope,
        ht.is_india_team AS home_india,
        at.id AS resolved_away_id,
        at.gender AS away_gender,
        at.age_group AS away_age,
        at.team_scope AS away_scope,
        at.is_india_team AS away_india
    FROM cricket_matches m
    LEFT JOIN cricket_team_aliases ha
        ON ha.alias_key = btrim(regexp_replace(lower(regexp_replace(COALESCE(m.teams->0->>'name', ''), '[^a-zA-Z0-9]+', ' ', 'g')), '\s+', ' ', 'g'))
    LEFT JOIN cricket_teams ht ON ht.id = COALESCE(m.home_team_id, ha.team_id)
    LEFT JOIN cricket_team_aliases aa
        ON aa.alias_key = btrim(regexp_replace(lower(regexp_replace(COALESCE(m.teams->1->>'name', ''), '[^a-zA-Z0-9]+', ' ', 'g')), '\s+', ' ', 'g'))
    LEFT JOIN cricket_teams at ON at.id = COALESCE(m.away_team_id, aa.team_id)
)
UPDATE cricket_matches m
SET
    home_team_id = COALESCE(m.home_team_id, mt.resolved_home_id),
    away_team_id = COALESCE(m.away_team_id, mt.resolved_away_id),
    category = COALESCE(
        m.category,
        CASE
            WHEN mt.home_gender = 'WOMENS' OR mt.away_gender = 'WOMENS'
                 OR lower(COALESCE(mt.series, '')) ~ '(^|[^a-z])women' THEN 'WOMENS'
            WHEN mt.home_age IN ('U19', 'U23') OR mt.away_age IN ('U19', 'U23')
                 OR lower(COALESCE(mt.series, '')) ~ '(under.?19|u.?19|youth)' THEN 'YOUTH'
            WHEN mt.home_gender = 'MENS' AND (mt.away_gender = 'MENS' OR mt.away_gender IS NULL) THEN 'MENS'
            WHEN mt.away_gender = 'MENS' AND mt.home_gender IS NULL THEN 'MENS'
            ELSE 'UNKNOWN'
        END
    ),
    scope = COALESCE(
        m.scope,
        CASE
            WHEN mt.home_scope = 'TOURNAMENT_SLOT' OR mt.away_scope = 'TOURNAMENT_SLOT' THEN 'TOURNAMENT_SLOT'
            WHEN mt.home_scope = 'FRANCHISE' OR mt.away_scope = 'FRANCHISE' THEN 'FRANCHISE'
            WHEN mt.home_scope = 'DOMESTIC' OR mt.away_scope = 'DOMESTIC' THEN 'DOMESTIC'
            WHEN mt.home_scope = 'INTERNATIONAL' OR mt.away_scope = 'INTERNATIONAL' THEN 'INTERNATIONAL'
            ELSE 'UNKNOWN'
        END
    ),
    is_india_match = (m.is_india_match OR COALESCE(mt.home_india, FALSE) OR COALESCE(mt.away_india, FALSE)),
    india_category = COALESCE(
        m.india_category,
        CASE
            WHEN NOT (COALESCE(mt.home_india, FALSE) OR COALESCE(mt.away_india, FALSE)) THEN NULL
            WHEN mt.resolved_home_id IN ('team-in-india-mens-u19', 'team-in-india-womens-u19')
              OR mt.resolved_away_id IN ('team-in-india-mens-u19', 'team-in-india-womens-u19') THEN 'YOUTH_U19'
            WHEN mt.resolved_home_id IN ('team-in-india-mens-a', 'team-in-india-womens-a')
              OR mt.resolved_away_id IN ('team-in-india-mens-a', 'team-in-india-womens-a') THEN 'INDIA_A'
            WHEN mt.resolved_home_id = 'team-in-india-womens-senior'
              OR mt.resolved_away_id = 'team-in-india-womens-senior' THEN 'WOMENS_INTERNATIONAL'
            WHEN mt.resolved_home_id = 'team-in-india-mens-senior'
              OR mt.resolved_away_id = 'team-in-india-mens-senior' THEN 'MENS_INTERNATIONAL'
            WHEN mt.home_scope = 'DOMESTIC' OR mt.away_scope = 'DOMESTIC' THEN 'DOMESTIC_INDIA'
            WHEN mt.home_scope = 'FRANCHISE' OR mt.away_scope = 'FRANCHISE' THEN 'FRANCHISE_INDIA'
            ELSE NULL
        END
    )
FROM match_teams mt
WHERE m.id = mt.match_id
  AND (
      (m.home_team_id IS NULL AND mt.resolved_home_id IS NOT NULL)
      OR (m.away_team_id IS NULL AND mt.resolved_away_id IS NOT NULL)
      OR m.category IS NULL
      OR m.scope IS NULL
      OR (m.is_india_match = FALSE AND (COALESCE(mt.home_india, FALSE) OR COALESCE(mt.away_india, FALSE)))
      OR (m.india_category IS NULL AND (COALESCE(mt.home_india, FALSE) OR COALESCE(mt.away_india, FALSE)))
  );

-- Unambiguous series name -> series_id backfill (exact single match only)
WITH unique_series AS (
    SELECT lower(btrim(name)) AS norm_name, min(id) AS series_id
    FROM cricket_series
    WHERE COALESCE(btrim(name), '') <> ''
    GROUP BY lower(btrim(name))
    HAVING count(*) = 1
)
UPDATE cricket_matches m
SET series_id = us.series_id
FROM unique_series us
WHERE m.series_id IS NULL
  AND m.series IS NOT NULL
  AND lower(btrim(m.series)) = us.norm_name;
