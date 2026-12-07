-- ==============================================================================
-- EARTHPULSE Database Schema Migration V9
-- Phase 13R: Publisher Coverage Expansion & Source Activation
-- Idempotently adds verified Global/India official RSS publishers, repairs
-- redirected/moved official feed URLs, activates policy-permitted RSS feeds,
-- and marks HTTP 403/404/robots-restricted domains inactive for polling.
-- ==============================================================================

-- 1. Update moved/redirected official RSS feed URLs on existing seed sources
UPDATE publisher_sources s
SET source_url = 'https://www.deccanherald.com/stories.rss',
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain = 'deccanherald.com'
  AND s.source_url = 'https://www.deccanherald.com/rss/top-stories.rss'
  AND NOT EXISTS (
      SELECT 1 FROM publisher_sources s2
      WHERE s2.publisher_id = p.id
        AND s2.source_url = 'https://www.deccanherald.com/stories.rss'
  );

UPDATE publisher_sources s
SET source_url = 'https://feeds.feedburner.com/ScrollinArticles.rss',
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain = 'scroll.in'
  AND s.source_url = 'https://scroll.in/feed'
  AND NOT EXISTS (
      SELECT 1 FROM publisher_sources s2
      WHERE s2.publisher_id = p.id
        AND s2.source_url = 'https://feeds.feedburner.com/ScrollinArticles.rss'
  );

UPDATE publisher_sources s
SET source_url = 'https://thebetterindia.com/rss',
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain = 'thebetterindia.com'
  AND s.source_url = 'https://www.thebetterindia.com/feed/'
  AND NOT EXISTS (
      SELECT 1 FROM publisher_sources s2
      WHERE s2.publisher_id = p.id
        AND s2.source_url = 'https://thebetterindia.com/rss'
  );

UPDATE publisher_sources s
SET source_url = 'https://www.theguardian.com/uk/environment/rss',
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain = 'theguardian.com'
  AND s.source_url = 'https://www.theguardian.com/environment/rss'
  AND NOT EXISTS (
      SELECT 1 FROM publisher_sources s2
      WHERE s2.publisher_id = p.id
        AND s2.source_url = 'https://www.theguardian.com/uk/environment/rss'
  );

UPDATE publisher_sources s
SET source_url = 'https://www.scmp.com/rss/91/feed/',
    cooldown_until = NULL,
    next_fetch_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain = 'scmp.com'
  AND s.source_url = 'https://www.scmp.com/rss/91/feed'
  AND NOT EXISTS (
      SELECT 1 FROM publisher_sources s2
      WHERE s2.publisher_id = p.id
        AND s2.source_url = 'https://www.scmp.com/rss/91/feed/'
  );

-- 2. Register newly verified official India publishers (idempotent)
INSERT INTO news_publishers (
    name, canonical_domain, website_url, country, country_code, region, language,
    publisher_type, coverage_scope, topic_categories, trust_score, active,
    eligibility_status, health_status, robots_status
) VALUES
    ('The Indian Express', 'indianexpress.com', 'https://indianexpress.com', 'India', 'IN', 'National', 'en',
     'NATIONAL_NEWSPAPER', 'NATIONAL', 'India, Politics, World, Business, Explained', 0.90, true,
     'ALLOWED', 'UNKNOWN', 'ALLOWED'),
    ('Hindustan Times', 'hindustantimes.com', 'https://www.hindustantimes.com', 'India', 'IN', 'National', 'en',
     'NATIONAL_NEWSPAPER', 'NATIONAL', 'India, World, Economy, Cities', 0.88, true,
     'ALLOWED', 'UNKNOWN', 'ALLOWED'),
    ('Times of India', 'timesofindia.indiatimes.com', 'https://timesofindia.indiatimes.com', 'India', 'IN', 'National', 'en',
     'NATIONAL_NEWSPAPER', 'NATIONAL', 'India, Top Stories, World, Business', 0.88, true,
     'ALLOWED', 'UNKNOWN', 'ALLOWED')
ON CONFLICT (canonical_domain) DO NOTHING;

-- 3. Register verified official RSS sources for the newly added India publishers
INSERT INTO publisher_sources (
    publisher_id, source_name, source_type, source_url, category,
    eligibility_status, health_status, active, fetch_interval_minutes
)
SELECT p.id, v.source_name, 'RSS', v.source_url, v.category, 'ALLOWED', 'UNKNOWN', true, 15
FROM news_publishers p
JOIN (VALUES
    ('indianexpress.com', 'Indian Express Top Feed', 'https://indianexpress.com/feed/', 'Top Stories'),
    ('indianexpress.com', 'Indian Express India', 'https://indianexpress.com/section/india/feed/', 'National'),
    ('indianexpress.com', 'Indian Express World', 'https://indianexpress.com/section/world/feed/', 'International'),
    ('hindustantimes.com', 'HT India News', 'https://www.hindustantimes.com/feeds/rss/india-news/rssfeed.xml', 'National'),
    ('hindustantimes.com', 'HT World News', 'https://www.hindustantimes.com/feeds/rss/world-news/rssfeed.xml', 'International'),
    ('timesofindia.indiatimes.com', 'TOI Top Stories', 'https://timesofindia.indiatimes.com/rssfeedstopstories.cms', 'Top Stories'),
    ('timesofindia.indiatimes.com', 'TOI India News', 'https://timesofindia.indiatimes.com/rssfeeds/-2128936835.cms', 'National'),
    ('timesofindia.indiatimes.com', 'TOI World News', 'https://timesofindia.indiatimes.com/rssfeeds/296589292.cms', 'International')
) AS v(canonical_domain, source_name, source_url, category)
  ON p.canonical_domain = v.canonical_domain
ON CONFLICT (publisher_id, source_url) DO NOTHING;

-- 4. Synchronize verified permissive RSS publishers/sources (EarthPulseBot/1.0 verified)
UPDATE news_publishers
SET eligibility_status = 'ALLOWED',
    robots_status = 'ALLOWED',
    active = true,
    updated_at = CURRENT_TIMESTAMP
WHERE canonical_domain IN (
    'thehindu.com', 'bbc.com', 'dw.com', 'theguardian.com', 'aljazeera.com',
    'france24.com', 'euronews.com', 'npr.org', 'scmp.com',
    'indiatoday.in', 'abplive.com', 'deccanherald.com', 'scroll.in',
    'thebetterindia.com', 'indianexpress.com', 'hindustantimes.com', 'timesofindia.indiatimes.com'
);

UPDATE publisher_sources s
SET eligibility_status = 'ALLOWED',
    active = true,
    cooldown_until = NULL,
    next_fetch_at = COALESCE(s.next_fetch_at, CURRENT_TIMESTAMP),
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain IN (
      'thehindu.com', 'bbc.com', 'dw.com', 'theguardian.com', 'aljazeera.com',
      'france24.com', 'euronews.com', 'npr.org', 'scmp.com',
      'indiatoday.in', 'abplive.com', 'deccanherald.com', 'scroll.in',
      'thebetterindia.com', 'indianexpress.com', 'hindustantimes.com', 'timesofindia.indiatimes.com'
  );

-- 5. Keep restricted/blocked/unavailable sources explicitly inactive (never bypass 403/robots)
UPDATE news_publishers
SET active = false,
    eligibility_status = CASE
        WHEN canonical_domain = 'news.sky.com' THEN 'RESTRICTED'
        ELSE 'UNCERTAIN'
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE canonical_domain IN ('news.sky.com', 'business-standard.com', 'firstpost.com', 'news18.com', 'onmanorama.com');

UPDATE publisher_sources s
SET active = false,
    eligibility_status = CASE
        WHEN p.canonical_domain = 'news.sky.com' THEN 'RESTRICTED'
        ELSE 'UNCERTAIN'
    END,
    updated_at = CURRENT_TIMESTAMP
FROM news_publishers p
WHERE s.publisher_id = p.id
  AND p.canonical_domain IN ('news.sky.com', 'business-standard.com', 'firstpost.com', 'news18.com', 'onmanorama.com');
