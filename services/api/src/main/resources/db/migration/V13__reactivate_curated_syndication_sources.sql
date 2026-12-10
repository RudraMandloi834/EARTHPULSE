-- ==============================================================================
-- EARTHPULSE Database Schema Migration V13
-- Reactivate curated, policy-approved RSS sources that V9 deactivated.
--
-- V9 deactivated six domains (news.sky.com, business-standard.com,
-- firstpost.com, news18.com, onmanorama.com, ...) by setting BOTH the publisher
-- and its sources to active = false. V12 later re-allowed the policy-approved
-- domains, but it never restored active = true, so those feeds stayed excluded
-- from collection (`WHERE active = true`) ever since.
--
-- Safety:
--   * No rows are deleted and no credentials or article data are touched.
--   * Only domains whose publisher is already ALLOWED are reactivated, and only
--     RSS/ATOM sources on those publishers. Genuinely restricted domains
--     (news.sky.com) and unverified ones (ndtv.com) are left untouched.
--   * next_fetch_at is set to now() so the sources become due on the next run.
--   * Idempotent: re-running only zeroes health counters for the same rows.
-- ==============================================================================

UPDATE news_publishers
SET active = true,
    updated_at = CURRENT_TIMESTAMP
WHERE canonical_domain IN (
        'business-standard.com',
        'firstpost.com',
        'news18.com',
        'onmanorama.com'
      )
  AND eligibility_status = 'ALLOWED';

UPDATE publisher_sources ps
SET active = true,
    eligibility_status = 'ALLOWED',
    health_status = 'UNKNOWN',
    failure_count = 0,
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE p.id = ps.publisher_id
  AND p.canonical_domain IN (
        'business-standard.com',
        'firstpost.com',
        'news18.com',
        'onmanorama.com'
      )
  AND p.active = true
  AND p.eligibility_status = 'ALLOWED'
  AND ps.source_type IN ('RSS', 'ATOM')
  AND ps.eligibility_status = 'ALLOWED';
