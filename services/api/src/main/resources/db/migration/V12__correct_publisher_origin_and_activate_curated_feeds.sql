-- ==============================================================================
-- EARTHPULSE Database Migration V12
-- 1. Remove misleading publisher-origin coordinates from historical articles.
-- 2. Activate curated, policy-approved syndication publishers that were left
--    UNCERTAIN by the previous allow-list.
--
-- Safety:
--   * No rows are deleted.
--   * Only article geography is corrected where the old extractor recorded a
--     publisher-country fallback. Explicit city/state/country mentions and all
--     other processed article metadata are preserved.
-- ==============================================================================

-- 1. Historical publisher-origin fallbacks were stored at the publisher country
--    centroid (e.g. every locationless Indian article at 20.5937, 78.9629).
--    Publisher headquarters are provenance, not event location. Clear the
--    fabricated geography while keeping the audit signal in
--    geographic_matched_signals.
UPDATE processed_articles
SET latitude = NULL,
    longitude = NULL,
    location = NULL,
    city = NULL,
    state_province = NULL,
    country = NULL,
    country_code = NULL,
    geographic_confidence = 0.0,
    geographic_scope = 'UNCERTAIN',
    updated_at = CURRENT_TIMESTAMP
WHERE geographic_matched_signals IS NOT NULL
  AND geographic_matched_signals::text LIKE '%fallback_publisher_country%';

-- 2. These publishers serve official public RSS/Atom syndication feeds and are
--    covered by the corrected SourcePolicyEngine allow-list. They were seeded
--    as UNCERTAIN only because the old allow-list omitted their domains.
UPDATE news_publishers
SET eligibility_status = 'ALLOWED',
    updated_at = CURRENT_TIMESTAMP
WHERE canonical_domain IN (
        'cbc.ca',
        'news.sky.com',
        'onmanorama.com',
        'firstpost.com',
        'news18.com',
        'business-standard.com'
      )
  AND eligibility_status IN ('UNCERTAIN', 'TEMPORARILY_UNAVAILABLE');

UPDATE publisher_sources ps
SET eligibility_status = 'ALLOWED',
    health_status = 'UNKNOWN',
    failure_count = 0,
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE p.id = ps.publisher_id
  AND p.canonical_domain IN (
        'cbc.ca',
        'news.sky.com',
        'onmanorama.com',
        'firstpost.com',
        'news18.com',
        'business-standard.com'
      )
  AND ps.source_type IN ('RSS', 'ATOM')
  AND ps.eligibility_status IN ('UNCERTAIN', 'TEMPORARILY_UNAVAILABLE');
