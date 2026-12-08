-- ==============================================================================
-- EARTHPULSE Database Schema Migration V11
-- One-time recovery for sources marked POLICY_RESTRICTED by a transient 401/403
-- or edge/WAF response after V10 ran. Mirrors the existing safe manual recovery
-- (news-collector workflow input `reset_source_locks`) and only touches sources
-- whose parent publisher remains active and policy-ALLOWED.
--
-- This does not bypass a genuine policy restriction: publishers that are not
-- ALLOWED (for example domains marked RESTRICTED in V9) are never modified.
-- A source that still receives 401/403 will be re-restricted by the collector.
-- ==============================================================================

UPDATE publisher_sources ps
SET eligibility_status = 'ALLOWED',
    health_status = 'HEALTHY',
    failure_count = 0,
    cooldown_until = NULL,
    next_fetch_at = now(),
    updated_at = now()
FROM news_publishers pub
WHERE pub.id = ps.publisher_id
  AND ps.active = true
  AND pub.active = true
  AND pub.eligibility_status = 'ALLOWED'
  AND ps.eligibility_status = 'RESTRICTED'
  AND ps.health_status = 'POLICY_RESTRICTED'
  AND ps.source_type <> 'PERMITTED_HTML';
