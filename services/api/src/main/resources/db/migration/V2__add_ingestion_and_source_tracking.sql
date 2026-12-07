-- ==============================================================================
-- EARTHPULSE Database Schema Migration V2
-- Add deduplication columns (source_id, external_id) to events table
-- and create ingestion_source_status table for operational monitoring.
-- ==============================================================================

-- 1. Add source_id and external_id for upstream deduplication
ALTER TABLE events
    ADD COLUMN IF NOT EXISTS source_id VARCHAR(64),
    ADD COLUMN IF NOT EXISTS external_id VARCHAR(255);

-- 2. Create unique index for source-scoped idempotency
-- Guarantees repeated polling of the same upstream external ID never duplicates events
CREATE UNIQUE INDEX IF NOT EXISTS idx_events_source_external_id
    ON events (source_id, external_id)
    WHERE source_id IS NOT NULL AND external_id IS NOT NULL;

-- 3. Create ingestion_source_status operational table
CREATE TABLE IF NOT EXISTS ingestion_source_status (
    source_id VARCHAR(64) PRIMARY KEY,
    source_name VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    last_success_at TIMESTAMP WITH TIME ZONE,
    last_status VARCHAR(32) NOT NULL DEFAULT 'IDLE',
    last_error_message VARCHAR(1024),
    events_ingested_count BIGINT NOT NULL DEFAULT 0,
    events_updated_count BIGINT NOT NULL DEFAULT 0,
    consecutive_failures INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
