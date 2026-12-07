-- ==============================================================================
-- EARTHPULSE Database Schema Migration V8
-- Phase 13L: Global News Intelligence & Corroboration Engine
-- Adds event corroboration snapshots, conflicting report intelligence,
-- and breaking news tracking without duplicating existing tables.
-- ==============================================================================

-- 1. Table: event_corroboration_snapshots
-- Persists explainable corroboration, source diversity, breaking status,
-- and score breakdowns for clustered incidents.
CREATE TABLE IF NOT EXISTS event_corroboration_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cluster_id VARCHAR(128) NOT NULL,
    independent_publisher_count INT NOT NULL DEFAULT 0,
    total_article_count INT NOT NULL DEFAULT 0,
    syndicated_article_count INT NOT NULL DEFAULT 0,
    corroboration_strength VARCHAR(64) NOT NULL DEFAULT 'UNCONFIRMED',
    corroboration_score DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    distinct_countries_count INT NOT NULL DEFAULT 0,
    reporting_countries JSONB NOT NULL DEFAULT '[]'::jsonb,
    source_diversity JSONB NOT NULL DEFAULT '{}'::jsonb,
    breaking_news_state VARCHAR(32) NOT NULL DEFAULT 'NORMAL',
    is_breaking BOOLEAN NOT NULL DEFAULT false,
    breaking_velocity DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    conflict_count INT NOT NULL DEFAULT 0,
    conflicts_summary JSONB NOT NULL DEFAULT '[]'::jsonb,
    score_breakdown JSONB NOT NULL DEFAULT '{}'::jsonb,
    algorithm_version VARCHAR(32) NOT NULL DEFAULT '1.0.0',
    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_corroboration_cluster UNIQUE (cluster_id)
);

-- Query performance indexes
CREATE INDEX IF NOT EXISTS idx_corroboration_breaking ON event_corroboration_snapshots (is_breaking, breaking_news_state);
CREATE INDEX IF NOT EXISTS idx_corroboration_strength ON event_corroboration_snapshots (corroboration_strength);
CREATE INDEX IF NOT EXISTS idx_corroboration_calculated ON event_corroboration_snapshots (calculated_at DESC);
CREATE INDEX IF NOT EXISTS idx_corroboration_conflict_count ON event_corroboration_snapshots (conflict_count);

-- 2. Index on processed_articles for fast corroboration lookups across publishers
CREATE INDEX IF NOT EXISTS idx_processed_articles_norm_pub_cat 
    ON processed_articles (primary_category, normalized_published_at DESC)
    WHERE processing_status = 'PROCESSED';
