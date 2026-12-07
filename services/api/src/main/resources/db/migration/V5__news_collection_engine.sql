-- ==============================================================================
-- EARTHPULSE Database Schema Migration V5
-- Phase 13H: High-Performance Independent News Collection Engine
-- Enhances publisher_sources with per-source scheduling and atomic leases,
-- introduces collected_articles for deduplicated article metadata,
-- and adds collection_runs for execution observability.
-- ==============================================================================

-- 1. Extend publisher_sources with scheduling, caching, and lease management
ALTER TABLE publisher_sources
    ADD COLUMN IF NOT EXISTS next_fetch_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS last_attempt_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS last_http_status INT,
    ADD COLUMN IF NOT EXISTS last_fetch_duration_ms BIGINT,
    ADD COLUMN IF NOT EXISTS last_article_count INT DEFAULT 0,
    ADD COLUMN IF NOT EXISTS current_etag VARCHAR(255),
    ADD COLUMN IF NOT EXISTS current_last_modified VARCHAR(128),
    ADD COLUMN IF NOT EXISTS next_cursor VARCHAR(512),
    ADD COLUMN IF NOT EXISTS lease_id VARCHAR(64),
    ADD COLUMN IF NOT EXISTS lease_acquired_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS lease_expires_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS fetch_interval_minutes INT NOT NULL DEFAULT 15;

CREATE INDEX IF NOT EXISTS idx_sources_scheduling 
    ON publisher_sources (eligibility_status, active, next_fetch_at);

CREATE INDEX IF NOT EXISTS idx_sources_lease 
    ON publisher_sources (lease_expires_at);

-- 2. Deduplicated Collected Article Metadata Table
CREATE TABLE IF NOT EXISTS collected_articles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    publisher_id UUID NOT NULL REFERENCES news_publishers(id) ON DELETE CASCADE,
    source_id UUID NOT NULL REFERENCES publisher_sources(id) ON DELETE CASCADE,
    canonical_url VARCHAR(2048) NOT NULL,
    normalized_url_hash VARCHAR(64) NOT NULL,
    title VARCHAR(1024) NOT NULL,
    description TEXT,
    author VARCHAR(255),
    published_at TIMESTAMP WITH TIME ZONE,
    collected_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    content_fingerprint VARCHAR(64),
    language VARCHAR(16) DEFAULT 'en',
    raw_metadata JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_collected_article_source_url UNIQUE (source_id, normalized_url_hash)
);

CREATE INDEX IF NOT EXISTS idx_collected_articles_url_hash ON collected_articles (normalized_url_hash);
CREATE INDEX IF NOT EXISTS idx_collected_articles_published_at ON collected_articles (published_at DESC);
CREATE INDEX IF NOT EXISTS idx_collected_articles_collected_at ON collected_articles (collected_at DESC);
CREATE INDEX IF NOT EXISTS idx_collected_articles_publisher_id ON collected_articles (publisher_id);
CREATE INDEX IF NOT EXISTS idx_collected_articles_source_id ON collected_articles (source_id);

-- 3. Collection Execution Runs (Observability & Audit Trail)
CREATE TABLE IF NOT EXISTS collection_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_mode VARCHAR(32) NOT NULL,
    worker_id VARCHAR(64) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP WITH TIME ZONE,
    duration_ms BIGINT,
    status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    sources_due INT DEFAULT 0,
    sources_attempted INT DEFAULT 0,
    sources_succeeded INT DEFAULT 0,
    sources_not_modified INT DEFAULT 0,
    sources_failed INT DEFAULT 0,
    articles_discovered INT DEFAULT 0,
    articles_accepted INT DEFAULT 0,
    articles_duplicate INT DEFAULT 0,
    error_summary TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_collection_runs_started_at ON collection_runs (started_at DESC);
CREATE INDEX IF NOT EXISTS idx_collection_runs_status ON collection_runs (status);
