-- ==============================================================================
-- EARTHPULSE Database Schema Migration V3
-- Extend event domain model for time-bounded alerts, space weather,
-- scheduled events, and physical measurements.
-- ==============================================================================

ALTER TABLE events
    ADD COLUMN IF NOT EXISTS event_type VARCHAR(64),
    ADD COLUMN IF NOT EXISTS lifecycle_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS valid_from TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS valid_until TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS scheduled_time TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS raw_severity VARCHAR(64),
    ADD COLUMN IF NOT EXISTS measurement_value DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS measurement_unit VARCHAR(32);

-- Indexes for performance on lifecycle and event types
CREATE INDEX IF NOT EXISTS idx_events_lifecycle ON events (lifecycle_status);
CREATE INDEX IF NOT EXISTS idx_events_event_type ON events (event_type);
CREATE INDEX IF NOT EXISTS idx_events_validity ON events (valid_from, valid_until);

-- Backfill existing records with appropriate lifecycle and event types
UPDATE events
SET event_type = 'earthquake',
    lifecycle_status = 'OBSERVED',
    measurement_unit = 'magnitude'
WHERE source_id = 'usgs-earthquakes' AND event_type IS NULL;

UPDATE events
SET event_type = 'disaster',
    lifecycle_status = 'ACTIVE'
WHERE source_id = 'gdacs-disasters' AND event_type IS NULL;

UPDATE events
SET event_type = LOWER(category),
    lifecycle_status = 'ACTIVE'
WHERE simulated_demo = TRUE AND event_type IS NULL;
