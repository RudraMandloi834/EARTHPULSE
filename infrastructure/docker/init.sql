-- ==============================================================================
-- EARTHPULSE Database Initialization Script
-- Executed on first container start when database volume is initialized.
-- ==============================================================================

-- Enable PostGIS geospatial support
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS postgis_topology;

-- Enable UUID generation support
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- Log verification message
DO $$
BEGIN
  RAISE NOTICE 'EARTHPULSE database initialized with PostGIS %', postgis_full_version();
END $$;
