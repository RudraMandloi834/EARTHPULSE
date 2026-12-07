-- ==============================================================================
-- EARTHPULSE Database Schema Migration V6
-- Phase 13I: News Processing & Intelligence Pipeline
-- Adds processing lease and status columns to collected_articles,
-- creates processed_articles for enriched metadata and intelligence signals,
-- and creates processing_runs for pipeline batch execution telemetry.
-- ==============================================================================

-- 1. Extend collected_articles with processing status and distributed lease
ALTER TABLE collected_articles
    ADD COLUMN IF NOT EXISTS processing_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN IF NOT EXISTS processing_lease_id VARCHAR(64),
    ADD COLUMN IF NOT EXISTS processing_lease_expires_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS processed_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_collected_articles_processing 
    ON collected_articles (processing_status, processing_lease_expires_at);

-- 2. Processed & Enriched Articles Intelligence Table
CREATE TABLE IF NOT EXISTS processed_articles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    collected_article_id UUID NOT NULL REFERENCES collected_articles(id) ON DELETE CASCADE,
    publisher_id UUID NOT NULL REFERENCES news_publishers(id) ON DELETE CASCADE,
    source_id UUID NOT NULL REFERENCES publisher_sources(id) ON DELETE CASCADE,
    canonical_url VARCHAR(2048) NOT NULL,
    title VARCHAR(1024) NOT NULL,
    summary TEXT,
    author VARCHAR(255),
    normalized_published_at TIMESTAMP WITH TIME ZONE,
    published_at_confidence VARCHAR(32) NOT NULL DEFAULT 'EXACT',
    published_at_source VARCHAR(64) NOT NULL DEFAULT 'PROVIDER_TIMESTAMP',
    language VARCHAR(16) NOT NULL DEFAULT 'en',
    language_confidence DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    is_english BOOLEAN NOT NULL DEFAULT true,
    primary_category VARCHAR(64) NOT NULL,
    primary_category_confidence DOUBLE PRECISION NOT NULL,
    matched_categories JSONB NOT NULL DEFAULT '[]'::jsonb,
    country VARCHAR(128),
    country_code VARCHAR(8),
    state_province VARCHAR(128),
    city VARCHAR(128),
    region VARCHAR(128),
    locality VARCHAR(128),
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    geographic_confidence DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    geographic_scope VARCHAR(32) NOT NULL DEFAULT 'UNCERTAIN',
    geographic_matched_signals JSONB NOT NULL DEFAULT '[]'::jsonb,
    is_exact_duplicate BOOLEAN NOT NULL DEFAULT false,
    is_syndicated BOOLEAN NOT NULL DEFAULT false,
    syndication_cluster_id VARCHAR(64),
    syndication_similarity DOUBLE PRECISION,
    syndicated_source_count INT DEFAULT 1,
    processing_status VARCHAR(32) NOT NULL DEFAULT 'PROCESSED',
    processing_version VARCHAR(32) NOT NULL DEFAULT '1.0.0',
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processing_error TEXT,
    missing_metadata_flags JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_processed_article_collected UNIQUE (collected_article_id)
);

CREATE INDEX IF NOT EXISTS idx_processed_articles_primary_cat ON processed_articles (primary_category, normalized_published_at DESC);
CREATE INDEX IF NOT EXISTS idx_processed_articles_country ON processed_articles (country_code, normalized_published_at DESC);
CREATE INDEX IF NOT EXISTS idx_processed_articles_city ON processed_articles (city, normalized_published_at DESC);
CREATE INDEX IF NOT EXISTS idx_processed_articles_geo_scope ON processed_articles (geographic_scope);
CREATE INDEX IF NOT EXISTS idx_processed_articles_syndication ON processed_articles (syndication_cluster_id);
CREATE INDEX IF NOT EXISTS idx_processed_articles_status ON processed_articles (processing_status);
CREATE INDEX IF NOT EXISTS idx_processed_articles_published_at ON processed_articles (normalized_published_at DESC);

-- 3. Processing Execution Runs Table
CREATE TABLE IF NOT EXISTS processing_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    worker_id VARCHAR(64) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP WITH TIME ZONE,
    duration_ms BIGINT,
    status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    articles_claimed INT DEFAULT 0,
    articles_processed INT DEFAULT 0,
    articles_failed INT DEFAULT 0,
    articles_review_required INT DEFAULT 0,
    articles_syndicated INT DEFAULT 0,
    error_summary TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_processing_runs_started_at ON processing_runs (started_at DESC);
CREATE INDEX IF NOT EXISTS idx_processing_runs_status ON processing_runs (status);
