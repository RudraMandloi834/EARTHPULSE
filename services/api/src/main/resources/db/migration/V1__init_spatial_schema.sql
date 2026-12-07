-- ==============================================================================
-- EARTHPULSE Database Schema Migration V1
-- Initial spatial event table with PostGIS geometry and spatial GiST index.
-- Coordinate Reference System: WGS84 (SRID 4326).
-- ==============================================================================

-- Ensure PostGIS spatial extension is present
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE IF NOT EXISTS events (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    summary TEXT NOT NULL,
    category VARCHAR(32) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    veracity VARCHAR(16) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    altitude_meters DOUBLE PRECISION,
    location geometry(Point, 4326) NOT NULL,
    event_time TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    retrieved_at TIMESTAMP WITH TIME ZONE NOT NULL,
    source_name VARCHAR(255) NOT NULL,
    source_url VARCHAR(1024),
    simulated_demo BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- Constraints
    CONSTRAINT chk_events_latitude CHECK (latitude >= -90.0 AND latitude <= 90.0),
    CONSTRAINT chk_events_longitude CHECK (longitude >= -180.0 AND longitude <= 180.0)
);

-- Spatial GiST Index for high-speed bounding-box and range queries
CREATE INDEX IF NOT EXISTS idx_events_location ON events USING GIST (location);

-- Temporal and Category Filtering Indexes
CREATE INDEX IF NOT EXISTS idx_events_event_time ON events (event_time DESC);
CREATE INDEX IF NOT EXISTS idx_events_category_time ON events (category, event_time DESC);
CREATE INDEX IF NOT EXISTS idx_events_simulated ON events (simulated_demo);
