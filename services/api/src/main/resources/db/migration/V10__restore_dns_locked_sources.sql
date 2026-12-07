-- Restores publisher sources erroneously locked as POLICY_RESTRICTED during transient DNS outages
-- when their parent publisher remains active and policy ALLOWED, and corrects 0-success collection_runs status.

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
  AND ps.health_status = 'POLICY_RESTRICTED';

UPDATE collection_runs
SET status = 'FAILED'
WHERE status = 'COMPLETED'
  AND sources_attempted > 0
  AND COALESCE(sources_succeeded, 0) = 0
  AND COALESCE(sources_not_modified, 0) = 0
  AND COALESCE(sources_failed, 0) > 0;
