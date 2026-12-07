-- ==============================================================================
-- EARTHPULSE Database Schema Migration V4
-- Phase 13G: Global Publisher Discovery & Source Registry
-- Creates tables for publisher metadata, multi-method sources (RSS, Atom, APIs),
-- policy eligibility assessments, and health monitoring logs.
-- ==============================================================================

-- 1. News Publishers Registry
CREATE TABLE IF NOT EXISTS news_publishers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    canonical_domain VARCHAR(255) NOT NULL,
    website_url VARCHAR(1024) NOT NULL,
    country VARCHAR(100),
    country_code VARCHAR(8),
    region VARCHAR(100),
    language VARCHAR(16) NOT NULL DEFAULT 'en',
    publisher_type VARCHAR(64) NOT NULL,
    coverage_scope VARCHAR(64) NOT NULL DEFAULT 'NATIONAL',
    topic_categories VARCHAR(255),
    trust_score DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    eligibility_status VARCHAR(32) NOT NULL DEFAULT 'UNCERTAIN',
    health_status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN',
    robots_status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN',
    terms_url VARCHAR(1024),
    last_health_check_at TIMESTAMP WITH TIME ZONE,
    metadata JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_publishers_canonical_domain UNIQUE (canonical_domain)
);

CREATE INDEX IF NOT EXISTS idx_publishers_country_code ON news_publishers (country_code);
CREATE INDEX IF NOT EXISTS idx_publishers_type ON news_publishers (publisher_type);
CREATE INDEX IF NOT EXISTS idx_publishers_eligibility ON news_publishers (eligibility_status);
CREATE INDEX IF NOT EXISTS idx_publishers_health ON news_publishers (health_status);
CREATE INDEX IF NOT EXISTS idx_publishers_active ON news_publishers (active);
CREATE INDEX IF NOT EXISTS idx_publishers_created_at ON news_publishers (created_at DESC);

-- 2. Publisher Ingestion Sources (Feeds, APIs, HTML endpoints)
CREATE TABLE IF NOT EXISTS publisher_sources (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    publisher_id UUID NOT NULL REFERENCES news_publishers(id) ON DELETE CASCADE,
    source_name VARCHAR(255) NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    source_url VARCHAR(2048) NOT NULL,
    category VARCHAR(64),
    eligibility_status VARCHAR(32) NOT NULL DEFAULT 'UNCERTAIN',
    health_status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    last_checked_at TIMESTAMP WITH TIME ZONE,
    last_success_at TIMESTAMP WITH TIME ZONE,
    last_article_at TIMESTAMP WITH TIME ZONE,
    failure_count INT NOT NULL DEFAULT 0,
    cooldown_until TIMESTAMP WITH TIME ZONE,
    metadata JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_publisher_source_url UNIQUE (publisher_id, source_url)
);

CREATE INDEX IF NOT EXISTS idx_publisher_sources_publisher_id ON publisher_sources (publisher_id);
CREATE INDEX IF NOT EXISTS idx_publisher_sources_type ON publisher_sources (source_type);
CREATE INDEX IF NOT EXISTS idx_publisher_sources_eligibility ON publisher_sources (eligibility_status);
CREATE INDEX IF NOT EXISTS idx_publisher_sources_health ON publisher_sources (health_status);
CREATE INDEX IF NOT EXISTS idx_publisher_sources_active ON publisher_sources (active);

-- 3. Publisher Policy Checks (Robots.txt, Terms, Paywalls, Machine-Readability)
CREATE TABLE IF NOT EXISTS publisher_policy_checks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    publisher_id UUID NOT NULL REFERENCES news_publishers(id) ON DELETE CASCADE,
    source_id UUID REFERENCES publisher_sources(id) ON DELETE CASCADE,
    checked_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    eligibility_status VARCHAR(32) NOT NULL,
    robots_status VARCHAR(32),
    crawler_user_agent VARCHAR(64),
    disallowed_paths TEXT,
    terms_reference_url VARCHAR(1024),
    anti_automation_detected BOOLEAN NOT NULL DEFAULT FALSE,
    paywall_detected BOOLEAN NOT NULL DEFAULT FALSE,
    policy_rationale TEXT NOT NULL,
    raw_evidence JSONB
);

CREATE INDEX IF NOT EXISTS idx_policy_checks_publisher ON publisher_policy_checks (publisher_id, checked_at DESC);
CREATE INDEX IF NOT EXISTS idx_policy_checks_eligibility ON publisher_policy_checks (eligibility_status);

-- 4. Publisher Health Checks (Latency, HTTP Status, Feed Parse Results)
CREATE TABLE IF NOT EXISTS publisher_health_checks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    publisher_id UUID NOT NULL REFERENCES news_publishers(id) ON DELETE CASCADE,
    source_id UUID NOT NULL REFERENCES publisher_sources(id) ON DELETE CASCADE,
    checked_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    http_status INT,
    response_time_ms BIGINT,
    success BOOLEAN NOT NULL,
    health_status VARCHAR(32) NOT NULL,
    error_message VARCHAR(1024),
    articles_discovered_count INT NOT NULL DEFAULT 0,
    latest_article_timestamp TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_health_checks_source ON publisher_health_checks (source_id, checked_at DESC);
CREATE INDEX IF NOT EXISTS idx_health_checks_publisher ON publisher_health_checks (publisher_id, checked_at DESC);
