-- ==============================================================================
-- EARTHPULSE Database Schema Migration V7
-- Phase 13J: Historical News Archive & Database Intelligence
-- Adds PostGIS spatial geometry and GiST index to processed_articles,
-- high-performance multi-column composite & partial indexes,
-- full-text GIN search indexes, and spatial synchronization triggers.
-- ==============================================================================

-- 1. Add PostGIS geometry Point (WGS84, SRID 4326) to processed_articles
ALTER TABLE processed_articles
    ADD COLUMN IF NOT EXISTS location geometry(Point, 4326);

-- 2. Backfill existing location points from verified latitude and longitude
UPDATE processed_articles
SET location = ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)
WHERE latitude IS NOT NULL AND longitude IS NOT NULL AND location IS NULL;

-- 3. Automatic trigger to synchronize location geometry on insert or coordinate update
CREATE OR REPLACE FUNCTION update_processed_article_location()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.latitude IS NOT NULL AND NEW.longitude IS NOT NULL THEN
        NEW.location = ST_SetSRID(ST_MakePoint(NEW.longitude, NEW.latitude), 4326);
    ELSE
        NEW.location = NULL;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_processed_articles_location ON processed_articles;
CREATE TRIGGER trg_processed_articles_location
BEFORE INSERT OR UPDATE OF latitude, longitude ON processed_articles
FOR EACH ROW EXECUTE FUNCTION update_processed_article_location();

-- 4. PostGIS Spatial GiST Index for high-speed radius & bounding-box searches
CREATE INDEX IF NOT EXISTS idx_processed_articles_location 
    ON processed_articles USING GIST (location);

-- 5. High-performance composite and partial query indexes
CREATE INDEX IF NOT EXISTS idx_processed_articles_publisher_time 
    ON processed_articles (publisher_id, normalized_published_at DESC);

CREATE INDEX IF NOT EXISTS idx_processed_articles_source_time 
    ON processed_articles (source_id, normalized_published_at DESC);

CREATE INDEX IF NOT EXISTS idx_processed_articles_state 
    ON processed_articles (state_province, normalized_published_at DESC) 
    WHERE state_province IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_processed_articles_country_cat_time 
    ON processed_articles (country_code, primary_category, normalized_published_at DESC);

CREATE INDEX IF NOT EXISTS idx_processed_articles_syndicated 
    ON processed_articles (syndication_cluster_id, normalized_published_at DESC) 
    WHERE is_syndicated = true;

CREATE INDEX IF NOT EXISTS idx_processed_articles_processed_at 
    ON processed_articles (processed_at DESC);

-- 6. Full-Text Search GIN Index for fast case-insensitive title and summary keyword discovery
CREATE INDEX IF NOT EXISTS idx_processed_articles_fts 
    ON processed_articles USING GIN (to_tsvector('english', title || ' ' || COALESCE(summary, '')));
